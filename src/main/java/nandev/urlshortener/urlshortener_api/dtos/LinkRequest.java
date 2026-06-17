package nandev.urlshortener.urlshortener_api.dtos;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.hibernate.validator.constraints.URL;

import java.time.Instant;

@Data
public class LinkRequest {
    @NotBlank
    @URL
    private String url;
}
