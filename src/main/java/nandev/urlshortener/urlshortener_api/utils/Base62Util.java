package nandev.urlshortener.urlshortener_api.utils;

public class Base62Util {

    private static final String CHARSET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    public static String encode(long value) {
        StringBuilder sb = new StringBuilder();

        while (value > 0) {
            sb.append(CHARSET.charAt((int) (value % 62)));
            value /= 62;
        }

        return sb.substring(0, 7);
    }
}
