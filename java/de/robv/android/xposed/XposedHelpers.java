package de.robv.android.xposed;

public class XposedHelpers {
    public static void findAndHookMethod(Class<?> cls, String methodName, Object... args) {}
    public static Object newInstance(Class<?> cls, Object... args) { try { return cls.newInstance(); } catch (Exception e) { return null; } }
    public static Object getObjectField(Object obj, String fieldName) { return null; }
    public static void callStaticMethod(Class<?> cls, String methodName, Object... args) {}
}
