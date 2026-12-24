package com.vanvatcorporation.doubleclips.impl;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;

/**
 * What the handles on the preview do for the selected clip: move / scale / turn its box, pull its corners into a perspective, or move
 * its pivot. The clip sheet sets it, the preview gizmo reads it. It belongs to one clip: any other clip has the plain box.
 */
public enum GizmoMode {
    BOX, PERSPECTIVE, PIVOT;

    private static java.lang.ref.WeakReference<Clip> clip = new java.lang.ref.WeakReference<>(null);
    private static GizmoMode mode = BOX;

    public static void set(Clip c, GizmoMode m) {
        clip = new java.lang.ref.WeakReference<>(m == BOX ? null : c);
        mode = m;
    }

    public static GizmoMode of(Clip c) { return c != null && c == clip.get() ? mode : BOX; }
}
