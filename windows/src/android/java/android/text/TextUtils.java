package android.text;

public final class TextUtils {
    private TextUtils() {}

    public static String join(CharSequence between, Iterable<String> parts) { return String.join(between, parts); }
}
