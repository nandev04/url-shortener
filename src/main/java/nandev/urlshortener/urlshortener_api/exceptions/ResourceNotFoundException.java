package nandev.urlshortener.urlshortener_api.exceptions;

/**
 * Base para exceções de recurso inexistente. Cada exceção de domínio estende esta classe,
 * assim o {@link GlobalExceptionHandler} não precisa conhecer cada caso específico.
 */
public abstract class ResourceNotFoundException extends RuntimeException {
    protected ResourceNotFoundException(String message) {
        super(message);
    }
}
