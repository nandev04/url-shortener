package nandev.urlshortener.urlshortener_api.model;

import lombok.*;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;

import java.time.Instant;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@DynamoDbBean
public class Link {
    private String shortCode;
    private String originalUrl;
    private Instant createdAt;
    private Long expiresAt;

    @DynamoDbPartitionKey
    public String getShortCode() {
        return shortCode;
    }
}
