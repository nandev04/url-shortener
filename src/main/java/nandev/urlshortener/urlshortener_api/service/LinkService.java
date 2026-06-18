package nandev.urlshortener.urlshortener_api.service;


import nandev.urlshortener.urlshortener_api.dtos.LinkRequest;
import nandev.urlshortener.urlshortener_api.model.Link;

public interface LinkService {
    Link createShortUrl(LinkRequest linkRequest);
}
