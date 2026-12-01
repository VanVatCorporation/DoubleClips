package com.vanvatcorporation.doubleclips.commands;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Group / Ungroup as ONE undo step: sets each clip's {@code groupId} to the planned value (null = ungrouped) and puts the old
 * values back on undo. Same as Desktop's applyGroupPlan.
 */
public class GroupClipsCommand implements CommandUtils.Command {
    private final EditingActivity activity;
    private final String name;
    private final Map<EditingActivity.Clip, String> after;
    private final Map<EditingActivity.Clip, String> before = new LinkedHashMap<>();

    public GroupClipsCommand(EditingActivity activity, String name, Map<EditingActivity.Clip, String> plan) {
        this.activity = activity;
        this.name = name;
        this.after = new LinkedHashMap<>(plan);
        for (EditingActivity.Clip c : after.keySet()) before.put(c, c.groupId);
    }

    @Override
    public void execute() {
        apply(after);
    }

    @Override
    public void undo() {
        apply(before);
    }

    private void apply(Map<EditingActivity.Clip, String> ids) {
        for (Map.Entry<EditingActivity.Clip, String> e : ids.entrySet()) e.getKey().groupId = e.getValue();
        activity.refreshGroupMarks();
    }

    @Override
    public String toString() {
        return name;
    }
}
