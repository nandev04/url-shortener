package nandev.urlshortener.urlshortener_api.dto;

import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.URL;

public record GetLinkRequest(@NotBlank @URL String url) {
}
