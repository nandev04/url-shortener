package nandev.urlshortener.urlshortener_api.repository;

import nandev.urlshortener.urlshortener_api.model.Link;

import java.util.Optional;

public interface LinkRepository {
    void save(Link linkEntity);

//    Optional<Link> findByShortCode(String shortCode);
}
