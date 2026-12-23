package com.vanvatcorporation.doubleclips.activities.template;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.format.DateUtils;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.CreatorActivity;
import com.vanvatcorporation.doubleclips.activities.editing.BaseEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen;
import com.vanvatcorporation.doubleclips.helper.CreatorApi;
import com.vanvatcorporation.doubleclips.helper.CreatorAvatars;
import com.vanvatcorporation.doubleclips.helper.NumberHelper;
import com.vanvatcorporation.doubleclips.helper.TemplateApi;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The comments of one template (opened from the comment button of the template preview), on the real server:
 * newest first and paged, replies grouped under their top-level comment (a reply to a reply stays under the same one),
 * like, reply, delete (your own, its replies go with it), post. When the author turned comments off the list is still
 * readable and the input says so.
 *
 * Posting text only for now; attachments (image / video / audio) that other clients posted show as a line under the text,
 * and a tap on the comment opens the first one.
 */
public class CommentsAreaScreen extends BaseEditSpecificAreaScreen {

    public RecyclerView commentsContainer;
    public CommentAdapter commentsAdapter;
    public EditText commentArea;

    private View submitButton;
    private View attachButton;
    private TextView attachmentsText;
    /** Files picked for the comment being written (at most TemplateApi.COMMENT_MAX_FILES). */
    private final java.util.List<Uri> attachments = new java.util.ArrayList<>();
    /** Set by the activity: opens the system file picker; the picked files come back through addAttachments. */
    public Runnable onPickAttachments;
    private TextView titleText;

    private TemplateAreaScreen.TemplateData data;
    /** Everything loaded so far, newest first (the server's order). */
    private final List<TemplateApi.Comment> loaded = new ArrayList<>();
    /** What the list shows: top-level comments, each followed by its replies (oldest first). */
    private final List<Row> rows = new ArrayList<>();
    private int nextPage = 1;
    private boolean hasMore, loading, commentsEnabled = true;
    private TemplateApi.Comment replyTo;
    /** Bumped on every (re)load so an answer for a template or page that is no longer shown is dropped. */
    private int session;

    private static final class Row {
        final TemplateApi.Comment comment;
        final boolean isReply;
        Row(TemplateApi.Comment comment, boolean isReply) { this.comment = comment; this.isReply = isReply; }
    }

    public CommentsAreaScreen(Context context) {
        super(context);
    }

    public CommentsAreaScreen(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public CommentsAreaScreen(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public CommentsAreaScreen(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    public void init() {
        super.init();
        commentArea = findViewById(R.id.commentArea);
        submitButton = findViewById(R.id.submitCommentButton);
        attachButton = findViewById(R.id.attachCommentButton);
        attachmentsText = findViewById(R.id.commentAttachmentsText);
        attachButton.setOnClickListener(v -> {
            if (attachments.size() >= TemplateApi.COMMENT_MAX_FILES) { toast(getContext().getString(R.string.comment_attach_max, TemplateApi.COMMENT_MAX_FILES)); return; }
            if (onPickAttachments != null) onPickAttachments.run();
        });
        attachmentsText.setOnClickListener(v -> { attachments.clear(); refreshAttachments(); });
        titleText = findViewById(R.id.titleText);
        commentsContainer = findViewById(R.id.commentContainer);

        LinearLayoutManager layoutManager = new LinearLayoutManager(getContext());
        commentsContainer.setLayoutManager(layoutManager);
        commentsAdapter = new CommentAdapter(getContext());
        commentsContainer.setAdapter(commentsAdapter);

        // the next page when the end of the list comes into view
        commentsContainer.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy > 0 && layoutManager.findLastVisibleItemPosition() >= rows.size() - 3) loadMore();
            }
        });

        commentArea.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(TemplateApi.COMMENT_MAX_CHARS)});
        submitButton.setOnClickListener(v -> post());
        titleText.setOnClickListener(v -> { if (replyTo != null) setReplyTo(null); });

        onClose.add(() -> commentArea.clearFocus());

        animationScreen = AnimationScreen.ToTop;
    }

    /** Called each time the panel opens: starts again from the newest comments of {@code template}. */
    public void fetchComments(TemplateAreaScreen.TemplateData template) {
        data = template;
        session++;
        loaded.clear();
        rows.clear();
        nextPage = 1;
        hasMore = true;
        loading = false;
        replyTo = null;
        commentsEnabled = template == null || template.isCommentsEnabled();
        commentArea.setText("");
        attachments.clear();
        refreshAttachments();
        refreshInputState();
        commentsAdapter.notifyDataSetChanged();
        loadMore();
    }

    private void loadMore() {
        if (data == null || loading || !hasMore) return;
        loading = true;
        final int mine = session;
        TemplateApi.fetchComments(getContext(), data.getTemplateId(), nextPage, new TemplateApi.ApiCallback<TemplateApi.CommentPage>() {
            @Override public void onSuccess(TemplateApi.CommentPage page) {
                if (mine != session) return;
                loading = false;
                nextPage++;
                hasMore = page.hasMore;
                commentsEnabled = page.commentsEnabled;
                if (data != null) data.setCommentsEnabled(page.commentsEnabled);
                for (TemplateApi.Comment c : page.comments) if (indexOf(c.commentId) < 0) loaded.add(c);
                rebuildRows();
                refreshInputState();
            }

            @Override public void onError(String message) {
                if (mine != session) return;
                loading = false;
                toast(message);
            }
        });
    }

    private int indexOf(String commentId) {
        for (int i = 0; i < loaded.size(); i++) if (loaded.get(i).commentId.equals(commentId)) return i;
        return -1;
    }

    /** Top-level comments (newest first) with their replies (oldest first) underneath. */
    private void rebuildRows() {
        Map<String, TemplateApi.Comment> byId = new HashMap<>();
        for (TemplateApi.Comment c : loaded) byId.put(c.commentId, c);

        List<TemplateApi.Comment> roots = new ArrayList<>();
        Map<String, List<TemplateApi.Comment>> replies = new HashMap<>();
        for (TemplateApi.Comment c : loaded) {
            TemplateApi.Comment root = c;
            for (int guard = 0; guard < 50 && root.replyToCommentId != null && byId.containsKey(root.replyToCommentId); guard++) {
                root = byId.get(root.replyToCommentId);
            }
            if (root == c) roots.add(c);
            else {
                List<TemplateApi.Comment> list = replies.get(root.commentId);
                if (list == null) { list = new ArrayList<>(); replies.put(root.commentId, list); }
                list.add(c);
            }
        }

        rows.clear();
        for (TemplateApi.Comment root : roots) {
            rows.add(new Row(root, false));
            List<TemplateApi.Comment> list = replies.get(root.commentId);
            if (list == null) continue;
            java.util.Collections.sort(list, (a, b) -> Long.compare(a.createdMs, b.createdMs));
            for (TemplateApi.Comment reply : list) rows.add(new Row(reply, true));
        }
        commentsAdapter.notifyDataSetChanged();
    }

    // ---- the input ---------------------------------------------------------------------------------------------------

    private void refreshInputState() {
        commentArea.setEnabled(commentsEnabled);
        submitButton.setVisibility(commentsEnabled ? View.VISIBLE : View.GONE);
        attachButton.setVisibility(commentsEnabled ? View.VISIBLE : View.GONE);
        if (!commentsEnabled) {
            commentArea.setHint(R.string.comments_turned_off);
            titleText.setText(R.string.comments);
        } else {
            setReplyTo(replyTo);
        }
    }

    /** The files the user picked (checked one by one: type and size); what passes is shown above the input. */
    public void addAttachments(java.util.List<Uri> picked) {
        for (Uri uri : picked) {
            if (attachments.size() >= TemplateApi.COMMENT_MAX_FILES) { toast(getContext().getString(R.string.comment_attach_max, TemplateApi.COMMENT_MAX_FILES)); break; }
            String problem = TemplateApi.checkCommentFile(getContext(), uri);
            if (problem != null) { toast(problem); continue; }
            if (!attachments.contains(uri)) attachments.add(uri);
        }
        refreshAttachments();
    }

    private void refreshAttachments() {
        if (attachments.isEmpty()) { attachmentsText.setVisibility(View.GONE); return; }
        attachmentsText.setText(getContext().getString(R.string.comment_attached, attachments.size()));
        attachmentsText.setVisibility(View.VISIBLE);
    }

    private void setReplyTo(TemplateApi.Comment target) {
        replyTo = target;
        if (!commentsEnabled) return;
        if (target == null) {
            titleText.setText(R.string.comments);
            commentArea.setHint(R.string.add_a_comment);
        } else {
            titleText.setText(getContext().getString(R.string.comment_replying_to, target.username));
            commentArea.setHint(getContext().getString(R.string.comment_reply_hint, target.username));
            commentArea.requestFocus();
        }
    }

    private void post() {
        if (data == null || !commentsEnabled) return;
        final String text = commentArea.getText().toString().trim();
        if (text.isEmpty() && attachments.isEmpty()) return;
        if (TemplateApi.viewer(getContext()) == null) { toast(getContext().getString(R.string.comment_login_required)); return; }

        submitButton.setEnabled(false);
        final TemplateAreaScreen.TemplateData template = data;
        TemplateApi.postComment(getContext(), template.getTemplateId(), text, replyTo == null ? null : replyTo.commentId, new java.util.ArrayList<>(attachments),
                new TemplateApi.ApiCallback<Integer>() {
                    @Override public void onSuccess(Integer count) {
                        submitButton.setEnabled(true);
                        if (template != data) return;
                        commentArea.setText("");
                        replyTo = null;
                        fetchComments(template);   // start again from the newest: the new comment is on top (or under its parent)
                    }

                    @Override public void onError(String message) {
                        submitButton.setEnabled(true);
                        toast(message);
                    }
                });
    }

    // ---- one comment's actions ---------------------------------------------------------------------------------------

    private void toggleLike(TemplateApi.Comment c) {
        final boolean want = !c.isLiked;
        final boolean wasLiked = c.isLiked;
        final int wasCount = c.likeCount;
        c.isLiked = want;
        c.likeCount = Math.max(0, c.likeCount + (want ? 1 : -1));
        commentsAdapter.notifyDataSetChanged();
        TemplateApi.setCommentLike(getContext(), c.commentId, want, new TemplateApi.ApiCallback<TemplateApi.Comment>() {
            @Override public void onSuccess(TemplateApi.Comment answer) {
                c.isLiked = answer.isLiked;
                c.likeCount = answer.likeCount;
                commentsAdapter.notifyDataSetChanged();
            }

            @Override public void onError(String message) {
                c.isLiked = wasLiked;
                c.likeCount = wasCount;
                commentsAdapter.notifyDataSetChanged();
                toast(message.equals("Login required") ? getContext().getString(R.string.comment_login_required) : message);
            }
        });
    }

    private void confirmDelete(TemplateApi.Comment c) {
        final TemplateAreaScreen.TemplateData template = data;
        if (template == null) return;
        new AlertDialog.Builder(getContext())
                .setTitle(R.string.comment_delete_title)
                .setMessage(R.string.comment_delete_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.comment_delete, (d, w) ->
                        TemplateApi.deleteComment(getContext(), template.getTemplateId(), c.commentId, new TemplateApi.ApiCallback<TemplateApi.DeleteResult>() {
                            @Override public void onSuccess(TemplateApi.DeleteResult result) {
                                if (template != data) return;
                                List<TemplateApi.Comment> keep = new ArrayList<>();
                                for (TemplateApi.Comment x : loaded) if (!result.deletedIds.contains(x.commentId)) keep.add(x);
                                loaded.clear();
                                loaded.addAll(keep);
                                if (replyTo != null && result.deletedIds.contains(replyTo.commentId)) setReplyTo(null);
                                rebuildRows();
                            }

                            @Override public void onError(String message) { toast(message); }
                        }))
                .show();
    }

    private void showMenu(View anchor, TemplateApi.Comment c) {
        PopupMenu menu = new PopupMenu(getContext(), anchor);
        final int reply = 1, delete = 2;
        if (commentsEnabled) menu.getMenu().add(0, reply, 0, R.string.comment_reply);
        String me = TemplateApi.viewer(getContext());
        if (me != null && me.equalsIgnoreCase(c.username)) menu.getMenu().add(0, delete, 1, R.string.comment_delete);
        if (menu.getMenu().size() == 0) return;
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == reply) setReplyTo(c);
            else if (item.getItemId() == delete) confirmDelete(c);
            return true;
        });
        menu.show();
    }

    private void toast(String message) {
        Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ---- the list ----------------------------------------------------------------------------------------------------

    public class CommentAdapter extends RecyclerView.Adapter<CommentViewHolder> {

        private final Context context;

        public CommentAdapter(Context context) {
            this.context = context;
        }

        @NonNull
        @Override
        public CommentViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(context).inflate(R.layout.cpn_comment_element, parent, false);
            return new CommentViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull CommentViewHolder holder, int position) {
            final Row row = rows.get(position);
            final TemplateApi.Comment c = row.comment;

            // a reply sits a step to the right of its parent
            ViewGroup.LayoutParams lp = holder.itemView.getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ((ViewGroup.MarginLayoutParams) lp).setMarginStart(dp(row.isReply ? 55 : 25));
                holder.itemView.setLayoutParams(lp);
            }

            boolean isAuthor = data != null && CreatorApi.same(c.username, data.getTemplateAuthor());
            holder.commenterUsername.setText("@" + c.username + (isAuthor ? " · " + getContext().getString(R.string.creator_author_badge) : ""));
            CreatorAvatars.load(holder.commenterAvatar, c.username);
            holder.commenterAvatar.setContentDescription(getContext().getString(R.string.creator_open_page, c.username));
            View.OnClickListener openPage = v -> CreatorActivity.open(getContext(), c.username);
            holder.commenterAvatar.setOnClickListener(openPage);
            holder.commenterUsername.setOnClickListener(openPage);
            holder.commentDate.setText(c.createdMs <= 0 ? "" : DateUtils.getRelativeTimeSpanString(
                    c.createdMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE));

            StringBuilder text = new StringBuilder(c.text == null ? "" : c.text);
            for (TemplateApi.CommentMedia m : c.media) {
                if (text.length() > 0) text.append('\n');
                text.append("📎 ").append(m.type == null ? "file" : m.type);
            }
            holder.commentContent.setText(text);
            holder.commentContent.setOnClickListener(v -> {
                if (c.media.isEmpty() || c.media.get(0).url == null) return;
                try {
                    getContext().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(c.media.get(0).url)));
                } catch (RuntimeException ignored) { /* no app can show it */ }
            });

            holder.heartCount.setText(c.likeCount > 0 ? NumberHelper.abbreviateNumber(c.likeCount) : "");
            holder.heartButton.setImageResource(c.isLiked ? R.drawable.baseline_favorite_24 : R.drawable.baseline_favorite_border_24);
            if (c.isLiked) holder.heartButton.setColorFilter(0xFFFF3B5C); else holder.heartButton.clearColorFilter();
            holder.heartButton.setOnClickListener(v -> toggleLike(c));
            holder.moreButton.setOnClickListener(v -> showMenu(v, c));
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }
    }

    public static class CommentViewHolder extends RecyclerView.ViewHolder {
        TextView commenterUsername, commentDate, commentContent, heartCount;
        ImageView commenterAvatar;
        ImageButton moreButton, heartButton;

        public CommentViewHolder(@NonNull View itemView) {
            super(itemView);

            commenterUsername = itemView.findViewById(R.id.commenterText);
            commentDate = itemView.findViewById(R.id.commentDate);
            commentContent = itemView.findViewById(R.id.commentContentText);
            commenterAvatar = itemView.findViewById(R.id.commenterAvatar);

            heartCount = itemView.findViewById(R.id.heartCount);

            moreButton = itemView.findViewById(R.id.moreButton);
            heartButton = itemView.findViewById(R.id.heartButton);
        }
    }
}
