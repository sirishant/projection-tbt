package hmgapi.hook;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Records observable app-loading effects; unexpected failures fail the host test. */
public final class ModContext {
    public final String id = "projection-tbt";
    public java.io.File dir;
    public final Map<String, Boolean> settings = new LinkedHashMap<String, Boolean>();
    public final Map<String, MethodHook> hooks = new LinkedHashMap<String, MethodHook>();
    public final List<String> natives = new ArrayList<String>();
    public final List<String> logs = new ArrayList<String>();
    public int cpStarts;
    public boolean settingBoolean(String key, boolean fallback) {
        return settings.containsKey(key) ? settings.get(key) : fallback;
    }
    public boolean missingTraps;
    public java.lang.reflect.Member hook(ClassLoader cl, String point, MethodHook hook) {
        if (missingTraps && point.startsWith("framework.NavigationCluster.updateTbtTrapInfo")) return null;
        hooks.put(point, hook);
        if (point.startsWith("framework.NavigationCluster.updateTbtTrapInfo")) {
            for (java.lang.reflect.Method m : FakeNavigationCluster.class.getDeclaredMethods())
                if (point.equals("framework.NavigationCluster." + m.getName().replace("TBT","Tbt"))) return m;
            throw new AssertionError(point);
        }
        return null;
    }
    public String excluded;
    public void nativePatchExcept(LoadedApp app, String lib, String skip) { excluded = skip; natives.add(lib); }
    public void nativePatch(LoadedApp app, String library) { natives.add(library); }
    public void publish(String service, Object value) {}
    public Class<?> appPart(LoadedApp app, String name) {
        if (!"hmgapi.mods.tbt.dipo.Dipo".equals(name)) throw new AssertionError(name);
        return CarPlayPart.class;
    }
    public void log(String message) { logs.add(message); }
    public void error(String message, Throwable error) { throw new AssertionError(message, error); }
    public boolean enabled() { return true; }
    public static String md5(String path) { return null; }
    public static final class CarPlayPart {
        public static void start(ModContext mod, LoadedApp app) { mod.cpStarts++; }
    }
}
