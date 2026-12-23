package com.vanvatcorporation.doubleclips.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.tabs.TabLayout;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.helper.CreatorApi;
import com.vanvatcorporation.doubleclips.helper.CreatorAvatars;
import com.vanvatcorporation.doubleclips.helper.NumberHelper;
import com.vanvatcorporation.doubleclips.helper.TemplateApi;
import com.vanvatcorporation.doubleclips.impl.AppCompatActivityImpl;

import java.util.ArrayList;
import java.util.List;

/** Following / Followers of a creator. A row opens that person's page; its button follows them. */
public class CreatorPeopleActivity extends AppCompatActivityImpl {

    static void open(android.app.Activity from, CreatorApi.Creator c, boolean followers) {
        if (c == null) return;
        from.startActivity(new Intent(from, CreatorPeopleActivity.class).putExtra("username", c.username).putExtra("title", c.title())
                .putExtra("followerCount", c.followerCount).putExtra("followingCount", c.followingCount).putExtra("followers", followers));
    }

    private String username;
    private boolean followers;
    private final List<CreatorApi.Creator> people = new ArrayList<>();
    private String cursor;
    private boolean loading, hasMore = true;
    private int generation;
    private TextView status;
    private final Adapter adapter = new Adapter();
    private final CreatorApi.FollowListener listener = who -> adapter.notifyDataSetChanged();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.layout_creator_people);
        Intent in = getIntent();
        username = in.getStringExtra("username");
        followers = in.getBooleanExtra("followers", true);
        ((TextView) findViewById(R.id.peopleTitle)).setText(in.getStringExtra("title"));
        findViewById(R.id.peopleBack).setOnClickListener(v -> finish());
        status = findViewById(R.id.peopleStatus);
        status.setOnClickListener(v -> load());

        RecyclerView list = findViewById(R.id.peopleList);
        LinearLayoutManager layout = new LinearLayoutManager(this);
        list.setLayoutManager(layout);
        list.setAdapter(adapter);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy > 0 && layout.findLastVisibleItemPosition() >= people.size() - 8) load();
            }
        });

        TabLayout tabs = findViewById(R.id.peopleTabs);
        tabs.addTab(tabs.newTab().setText(getString(R.string.creator_following) + " " + NumberHelper.abbreviateNumber(in.getIntExtra("followingCount", 0))), !followers);
        tabs.addTab(tabs.newTab().setText(getString(R.string.creator_followers) + " " + NumberHelper.abbreviateNumber(in.getIntExtra("followerCount", 0))), followers);
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) { followers = tab.getPosition() == 1; restart(); }
            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { }
        });
        CreatorApi.addListener(listener);
        restart();
    }

    @Override
    protected void onDestroy() {
        CreatorApi.removeListener(listener);
        super.onDestroy();
    }

    private void restart() {
        generation++;
        people.clear();
        adapter.notifyDataSetChanged();
        cursor = null;
        hasMore = true;
        loading = false;
        load();
    }

    private void load() {
        if (loading || !hasMore) return;
        loading = true;
        say(getString(R.string.assets_loading));
        final int gen = generation;
        CreatorApi.fetchPeople(this, username, followers, cursor, new TemplateApi.ApiCallback<CreatorApi.People>() {
            @Override public void onSuccess(CreatorApi.People page) {
                if (gen != generation) return;
                loading = false;
                cursor = page.nextCursor;
                hasMore = page.hasMore && cursor != null;
                people.addAll(page.items);
                adapter.notifyDataSetChanged();
                if (page.items.isEmpty() && hasMore) { load(); return; }
                say(getString(followers ? R.string.creator_no_followers : R.string.creator_no_following));
            }
            @Override public void onError(String message) {
                if (gen != generation) return;
                loading = false;
                say(getString(R.string.assets_error_retry, message));
                if (!people.isEmpty()) Toast.makeText(CreatorPeopleActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** Only shown while the list is empty. */
    private void say(String text) {
        status.setText(text);
        status.setVisibility(people.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private final class Adapter extends RecyclerView.Adapter<Row> {
        @NonNull @Override public Row onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new Row(LayoutInflater.from(parent.getContext()).inflate(R.layout.cpn_creator_person, parent, false));
        }

        @Override public void onBindViewHolder(@NonNull Row row, int position) {
            final CreatorApi.Creator c = people.get(position);
            CreatorAvatars.load(row.avatar, c.username);
            row.name.setText(c.title());
            row.id.setText("@" + c.username);
            row.follow.setVisibility(CreatorApi.canFollow(CreatorPeopleActivity.this, c.username) ? View.VISIBLE : View.GONE);
            CreatorActivity.paintFollow(row.follow, c.username);
            row.follow.setOnClickListener(v -> CreatorActivity.toggleFollow(CreatorPeopleActivity.this, c.username, null));
            row.itemView.setOnClickListener(v -> CreatorActivity.open(CreatorPeopleActivity.this, c.username));
        }

        @Override public int getItemCount() { return people.size(); }
    }

    private static final class Row extends RecyclerView.ViewHolder {
        final ImageView avatar;
        final TextView name, id;
        final MaterialButton follow;
        Row(View v) {
            super(v);
            avatar = v.findViewById(R.id.personAvatar);
            name = v.findViewById(R.id.personName);
            id = v.findViewById(R.id.personUsername);
            follow = v.findViewById(R.id.personFollow);
        }
    }
}
