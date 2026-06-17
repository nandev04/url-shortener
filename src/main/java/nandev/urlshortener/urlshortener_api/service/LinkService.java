package nandev.urlshortener.urlshortener_api.service;

import org.springframework.stereotype.Service;

@Service
public class LinkService {

    public String generateHash() {
        return java.util.UUID.randomUUID().toString().substring(0,8);
    }

}
