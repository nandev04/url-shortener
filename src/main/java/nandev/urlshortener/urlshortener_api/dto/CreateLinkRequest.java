package nandev.urlshortener.urlshortener_api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.URL;


public record CreateLinkRequest(
        @NotBlank
        @URL
        @Schema(description = "URL a ser encurtada",
                format = "uri",
                example = "https://exemplo.com/um/caminho/bem/longo")
        String url) {
}
