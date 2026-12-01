package nandev.urlshortener.urlshortener_api.utils;

public class Base62Util {

    private static final String CHARSET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    /**
     * Codifica {@code value} em base 62 com tamanho fixo de {@code length} caracteres,
     * preenchendo com '0' quando o valor é pequeno demais para preencher todas as casas.
     */
    public static String encode(long value, int length) {
        StringBuilder sb = new StringBuilder(length);
        long remaining = value;

        for (int i = 0; i < length; i++) {
            sb.append(CHARSET.charAt((int) Math.floorMod(remaining, 62)));
            remaining /= 62;
        }

        return sb.toString();
    }
}
