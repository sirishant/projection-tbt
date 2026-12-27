package hmgapi.mods.tbt;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import hmgapi.hook.Car;
import hmgapi.hook.MethodHook;
import hmgapi.hook.ModContext;
import hmgapi.hook.Points;

/**
 * The distance bar under Android Auto and CarPlay, in the car navigation's own trap frame
 * (docs/ar-hud.md, "The distance bar and the speed limit").
 *
 * The cluster draws the bar from the trap frame (NavigationCluster.updateTBTTrapInfo, or
 * updateTBTTrapInfoNew with a NaviTbtTrapInfo), not from the turn frame, and the same frame
 * sets the speed-limit sign: whoever sends it last sets both. While a phone guides, the car
 * navigation keeps sending it with the bar 0 when its speed limit changes. So the bar goes
 * into the navigation's own frames here, in its process:
 *
 * - AaTurns and CpTurns send the level they show (BAR broadcast, CarLink.bar) when it
 *   changes and every 2 s while it's on.
 * - Each trap frame the navigation sends gets that level, everything else in it stays the
 *   car's, except the Creta empty-sign presentation below.
 * - When the level changes, the navigation's last frame goes out again with it. Before the
 *   navigation has sent one in this process, stock GPM's empty frame (no limit) goes out with
 *   the level.
 * - It fails safe: with no level for STALE_MS, or no phone guiding, the frames go through as
 *   the navigation sends them, and its last one goes out again as it was.
 *
 * Use the mapped callbacks when present. Missing callbacks stay with stock navigation.
 */
final class TrapBar {
    static final String ACTION = "hmgapi.mods.tbt.BAR";
    static final String NAVIGATION = "com.mnsoft.navi";
    /** stock GPM's empty trap frame (no limit, no bar): what goes out before the navigation has sent one */
    static final int[] TRAP_CLEAR = { -1, -1, 3, -1, 0, 0, 0, 0, 15, 0xffff, 3, 0, 255, 15, 3, 3, 15 };
    /** the 17-int frame's bar level */
    static final int BAR = 11;
    static final long STALE_MS = 5000;

    /** the level from the phone's turns (-1: none) and when it came */
    private static int level = -1;
    private static long levelAt;
    /** the navigation's NavigationCluster and its last frame (ints, or the object form) */
    private static Object nc;
    /** the NavigationCluster made here while the navigation hadn't sent a trap frame (nc null) */
    private static Object made;
    private static int[] lastInts;
    private static Object lastInfo;
    private static Method intsMethod, infoMethod;
    /** set while this class sends a frame itself */
    private static final ThreadLocal<Boolean> OURS = new ThreadLocal<Boolean>();
    private static Handler main;
    private static Context navContext;

    private TrapBar() {}

    /** whether a frame sent now gets the level (pure, for the host test) */
    static boolean active(int level, long levelAt, long now, boolean phoneGuiding) {
        return level > 0 && now - levelAt <= STALE_MS && phoneGuiding;
    }

    /** a copy of a 17-int trap frame with this bar level */
    static int[] withBar(int[] f, int level) {
        int[] o = (f != null && f.length == TRAP_CLEAR.length ? f : TRAP_CLEAR).clone();
        o[BAR] = level;
        return o;
    }

    private static boolean creta260902;
    private static Field[] signFields;
    private static final String[] FIELDS = {
        "fixedSpeed","mobileSpeed","overSpeedAlarm","redlineSpeed","nonSpeed","warningZone",
        "curveWarning","mergeWarning","tollGateCurrency","tollGate","displayTG","barGraphLevel",
        "speedLimit","busSpeed","speedLimitType","speedLimitUnit","speedInfoType",
        "warningZone2","warningZone3","warningZone4","displayCountry","cameraSafetyAlert"
    };

    // Only the observed no-information frame. The extended warning fields
    // matter even with speedLimit=0. Unknown shapes and every alert pass through.
    static boolean blank(int[] f) {
        if (f == null || (f.length != 17 && f.length != 22)) return false;
        for (int i=0; i<f.length; i++) {
            if (i==BAR || (i==20 && f[i]==10)) continue;
            if (f[i] != (i==2 || i==14 ? 3 : i==15 ? 1 : 0)) return false;
        }
        return true;
    }
    static int[] display(int[] f, boolean aa) {
        if (!aa || !blank(f)) return f;
        // Speed and sign metadata from stock GpmNaviTBTManager.updateTBTTrapInfo.
        int[] copy=f.clone();
        System.arraycopy(TRAP_CLEAR,12,copy,12,5);
        return copy;
    }

    private static boolean showing(Context c) {
        return creta260902 && c != null && Car.androidAutoGuiding(c);
    }
    // Resolve once on this build. A different frame layout keeps stock signs.
    private static Field[] signFields(Class<?> cls) {
        if (!creta260902) return null;
        try {
            Field[] fields = new Field[FIELDS.length];
            for (int i=0; i<fields.length; i++) {
                fields[i] = cls.getField(FIELDS[i]);
                if (fields[i].getType() != int.class) return null;
            }
            return fields;
        } catch (Exception unknown) { return null; }
    }

    private static Object displayInfo(Object info, int bar, Context c) throws Exception {
        if (signFields != null && signFields[12].getInt(info) == 0) {
            int[] values = new int[signFields.length];
            for (int i=0; i<values.length; i++) values[i] = signFields[i].getInt(info);
            if (blank(values) && showing(c)) {
                Object result = copy(info, bar);
                for (int i=12; i<=16; i++) signFields[i].setInt(result, TRAP_CLEAR[i]);
                return result;
            }
        }
        return bar >= 0 ? copy(info, bar) : info;
    }

    /** In the car navigation: hooks its two trap calls, and listens for the level. */
    static void install(final ModContext mod, final Context context) {
        creta260902 = context != null && "eng.vmadmin.20260902.195123".equals(android.os.Build.VERSION.INCREMENTAL)
                && ("wp_daudioplus_su2iev_in".equals(android.os.Build.DEVICE)
                    || "wp_daudioplus_hyundai_in".equals(android.os.Build.DEVICE));
        MethodHook ints = new MethodHook() {
            @Override
            protected void beforeHookedMethod(Param p) {
                try {
                    if (p.args == null || p.args.length != TRAP_CLEAR.length) return;
                    boolean ours = OURS.get() != null;
                    int[] f = new int[TRAP_CLEAR.length];
                    for (int i = 0; i < f.length; i++) f[i] = (Integer) p.args[i];
                    synchronized (TrapBar.class) {
                        if (!ours) {
                            nc = p.thisObject;
                            lastInts = f;
                            lastInfo = null;
                        }
                        if (!ours && blank(f) && showing(context)) {
                            for (int i=12;i<=16;i++) p.args[i]=TRAP_CLEAR[i];
                        }
                        if (!ours && level > 0 && active(level, levelAt, SystemClock.elapsedRealtime(), Car.phoneGuiding(context))) p.args[BAR] = level;
                    }
                } catch (Throwable t) {
                    mod.error("distance bar: trap frame", t);
                }
            }
        };
        try {
            intsMethod = (Method) mod.hook(null, "framework.NavigationCluster.updateTbtTrapInfo", ints);
            if (intsMethod == null) return;
        } catch (Throwable t) {
            mod.error("distance bar: no updateTBTTrapInfo, the bar stays empty", t);
            return;
        }
        try {
            infoMethod = (Method) mod.hook(null, "framework.NavigationCluster.updateTbtTrapInfoNew", new MethodHook() {
                @Override
                protected void beforeHookedMethod(Param p) {
                    try {
                        if (OURS.get() != null || p.args == null || p.args.length != 1 || !(p.args[0] instanceof Parcelable)) return;
                        synchronized (TrapBar.class) {
                            nc = p.thisObject;
                            lastInfo = copy(p.args[0], -1);
                            lastInts = null;
                            int bar = level > 0 && active(level, levelAt, SystemClock.elapsedRealtime(),
                                    Car.phoneGuiding(context)) ? level : -1;
                            p.args[0] = displayInfo(p.args[0], bar, context);
                        }
                    } catch (Throwable t) {
                        mod.error("distance bar: trap object", t);
                    }
                }
            });
            if (infoMethod != null) signFields = signFields(infoMethod.getParameterTypes()[0]);
        } catch (Throwable t) {
            mod.error("distance bar: no updateTBTTrapInfoNew (only the int form)", t);
        }
        if (context == null) return;   // nothing to listen with (host)
        main = new Handler(Looper.getMainLooper());
        navContext = context;
        try {
            context.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    level(mod, context, i.getIntExtra("level", 0));
                }
            }, new IntentFilter(ACTION));
        } catch (Throwable t) {
            mod.error("distance bar: its level", t);
            return;
        }
        mod.log("navigation: the phone's distance bar goes in its trap frames (speed limit kept)");
    }

    private static final Runnable stale = new Runnable() {
        @Override
        public void run() {
            synchronized (TrapBar.class) {
                if (level < 0) return;
                level = -1;
            }
            resend(null, 0);   // the navigation's last frame as it was
        }
    };

    /** a level from the phone's turns: the navigation's last frame again when it changed */
    static void level(ModContext mod, Context context, int l) {
        boolean changed;
        synchronized (TrapBar.class) {
            changed = l != level;
            level = l;
            levelAt = SystemClock.elapsedRealtime();
        }
        main.removeCallbacks(stale);
        if (l > 0) main.postDelayed(stale, STALE_MS);
        if (changed) resend(mod, Math.max(0, l));
    }

    /** the navigation's last trap frame with this bar (the empty frame before it sent one) */
    static void resend(ModContext mod, int bar) {
        Object target, info;
        int[] f;
        synchronized (TrapBar.class) {
            target = nc;
            info = lastInfo;
            f = lastInts;
        }
        OURS.set(Boolean.TRUE);
        try {
            if (target == null) {
                // none of the navigation's own yet: one made here, kept, so the level's drop to
                // 0 (or going stale) also goes out, and the bar doesn't stay at its last level
                synchronized (TrapBar.class) {
                    target = made;
                }
                if (target == null) {
                    if (bar <= 0) return;
                    target = Points.newInstance(null, "framework.navigation_cluster.new", navContext);
                    if (target == null) return;
                    synchronized (TrapBar.class) {
                        made = target;
                    }
                }
            }
            if (info != null && infoMethod != null) {
                infoMethod.invoke(target, displayInfo(info, bar, navContext));
            } else if (intsMethod != null) {
                int[] o = display(withBar(f, bar), blank(f) && showing(navContext));
                Object[] a = new Object[o.length];
                for (int i = 0; i < o.length; i++) a[i] = o[i];
                intsMethod.invoke(target, a);
            }
        } catch (Throwable t) {
            if (mod != null) mod.error("distance bar: sending it", t);
        } finally {
            OURS.remove();
        }
    }

    /** a copy of a NaviTbtTrapInfo (through its Parcel), with this bar level (-1: as it is) */
    static Object copy(Object info, int bar) throws Exception {
        Parcel p = Parcel.obtain();
        try {
            ((Parcelable) info).writeToParcel(p, 0);
            p.setDataPosition(0);
            Object o = info.getClass().getConstructor(Parcel.class).newInstance(p);
            if (bar >= 0) o.getClass().getField("barGraphLevel").setInt(o, bar);
            return o;
        } finally {
            p.recycle();
        }
    }
}
