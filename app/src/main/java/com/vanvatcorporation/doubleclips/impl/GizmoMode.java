package com.vanvatcorporation.doubleclips.impl;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;

/**
 * What the handles on the preview do for the selected clip: move / scale / turn its box, or pull its corners into a perspective. The
 * pivot's cross is there in both. The clip sheet sets it, the preview gizmo reads it. It belongs to one clip: any other clip has the plain box.
 */
public enum GizmoMode {
    BOX, PERSPECTIVE;

    private static java.lang.ref.WeakReference<Clip> clip = new java.lang.ref.WeakReference<>(null);
    private static GizmoMode mode = BOX;

    public static void set(Clip c, GizmoMode m) {
        clip = new java.lang.ref.WeakReference<>(m == BOX ? null : c);
        mode = m;
    }

    public static GizmoMode of(Clip c) { return c != null && c == clip.get() ? mode : BOX; }
}
