package nandev.urlshortener.urlshortener_api.service;


import nandev.urlshortener.urlshortener_api.dto.LinkRequest;
import nandev.urlshortener.urlshortener_api.model.Link;

public interface LinkService {
    Link createShortUrl(LinkRequest linkRequest);
}
