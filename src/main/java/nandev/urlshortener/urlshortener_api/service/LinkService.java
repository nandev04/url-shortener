package nandev.urlshortener.urlshortener_api.service;


import nandev.urlshortener.urlshortener_api.dto.CreateLinkRequest;
import nandev.urlshortener.urlshortener_api.model.Link;

public interface LinkService {
    Link createShortUrl(CreateLinkRequest createLinkRequest);

    String getLinkRedirect(String shortCode);
}
