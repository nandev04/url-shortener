package nandev.urlshortener.urlshortener_api.repository;

import nandev.urlshortener.urlshortener_api.model.Link;
import org.springframework.data.mongodb.repository.MongoRepository;


public interface LinkRepository extends MongoRepository<Link, String> {
}
