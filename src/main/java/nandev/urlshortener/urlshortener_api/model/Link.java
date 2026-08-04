package nandev.urlshortener.urlshortener_api.model;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Document(collection = "Links")
public class Link {
    @Id
    private String shortCode;
    private String originalUrl;
    private Instant createdAt;
    private Long expiresAt;

}
