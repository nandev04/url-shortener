package nandev.urlshortener.urlshortener_api.service;

import lombok.RequiredArgsConstructor;
import nandev.urlshortener.urlshortener_api.dto.CreateLinkRequest;
import nandev.urlshortener.urlshortener_api.exceptions.LinkNotFoundException;
import nandev.urlshortener.urlshortener_api.model.Link;
import nandev.urlshortener.urlshortener_api.repository.LinkRepository;
import nandev.urlshortener.urlshortener_api.utils.Base62Util;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LinkServiceImpl implements LinkService {

    private static final int HASH_LENGTH = 8;

    private final LinkRepository linkRepository;

    public Link createShortUrl(CreateLinkRequest createLinkRequest) {
        String hash = generateHash();

        Link link = Link.builder()
                .hash(hash)
                .originalUrl(createLinkRequest.url())
                .createdAt(Instant.now())
                .build();

        linkRepository.save(link);

        return link;
    }

    public String getLinkRedirect(String hash) {
        return linkRepository.findById(hash)
                .map(Link::getOriginalUrl)
                .orElseThrow(LinkNotFoundException::new);
    }

    private String generateHash() {
        // & Long.MAX_VALUE zera o bit de sinal: o Base62Util espera um valor não negativo.
        long bits = UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE;
        return Base62Util.encode(bits, HASH_LENGTH);
    }
}
