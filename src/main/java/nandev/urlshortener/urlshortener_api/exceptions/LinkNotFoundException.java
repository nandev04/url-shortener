package nandev.urlshortener.urlshortener_api.exceptions;

public class LinkNotFoundException extends RuntimeException {
    public LinkNotFoundException() {
        super("Link não encontrado para o código ");
    }
}
