package nandev.urlshortener.urlshortener_api.service;

import lombok.RequiredArgsConstructor;
import nandev.urlshortener.urlshortener_api.dto.LinkRequest;
import nandev.urlshortener.urlshortener_api.model.Link;
import nandev.urlshortener.urlshortener_api.repository.LinkRepository;
import nandev.urlshortener.urlshortener_api.utils.Base62Util;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Random;

@Service
@RequiredArgsConstructor
public class LinkServiceImpl implements LinkService {

    private final LinkRepository linkRepository;

    public Link createShortUrl(LinkRequest linkRequest) {
        String slug = Base62Util.encode(new Random().nextLong(Long.MAX_VALUE));
        Long expiresAt = Instant.now().plusSeconds(90L * 24 * 60 * 60).getEpochSecond();

        Link link = Link.builder()
                .shortCode(slug)
                .originalUrl(linkRequest.url())
                .createdAt(Instant.now())
                .expiresAt(expiresAt)
                .build();

        this.linkRepository.save(link);

        return link;
    }
}
