package android.os;

/** El nombre con el que el administrador ve este equipo. */
public final class Build {
    public static final String MANUFACTURER = "PC";
    public static final String MODEL = name();

    private Build() {}

    private static String name() {
        String name = System.getenv("COMPUTERNAME");
        return name == null || name.isEmpty() ? "Windows" : "Windows " + name;
    }
}
