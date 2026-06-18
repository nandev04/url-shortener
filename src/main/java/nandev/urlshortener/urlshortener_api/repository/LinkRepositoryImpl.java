package nandev.urlshortener.urlshortener_api.repository;

import nandev.urlshortener.urlshortener_api.model.Link;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;

@Repository
public class LinkRepositoryImpl implements LinkRepository {

    private final DynamoDbTable<Link> table;

    public LinkRepositoryImpl(DynamoDbEnhancedClient client) {
        this.table = client.table("links", TableSchema.fromBean(Link.class));
    }

    @Override
    public void save(Link linkEntity) {
        table.putItem(linkEntity);
    }
}
