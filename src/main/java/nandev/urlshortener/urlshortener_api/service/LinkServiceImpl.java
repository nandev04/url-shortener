package nandev.urlshortener.urlshortener_api.service;

import lombok.RequiredArgsConstructor;
import nandev.urlshortener.urlshortener_api.dto.CreateLinkRequest;
import nandev.urlshortener.urlshortener_api.exceptions.LinkNotFoundException;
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

    public Link createShortUrl(CreateLinkRequest createLinkRequest) {
        String slug = Base62Util.encode(new Random().nextLong(Long.MAX_VALUE));
        Long expiresAt = Instant.now().plusSeconds(90L * 24 * 60 * 60).getEpochSecond();

        Link link = Link.builder()
                .shortCode(slug)
                .originalUrl(createLinkRequest.url())
                .createdAt(Instant.now())
                .expiresAt(expiresAt)
                .build();

        linkRepository.save(link);

        return link;
    }

    public String getLinkRedirect(String shortCode) {
        return linkRepository.findById(shortCode)
                .map(Link::getOriginalUrl)
                .orElseThrow(LinkNotFoundException::new);
    }
}
