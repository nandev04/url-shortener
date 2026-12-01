package nandev.urlshortener.urlshortener_api.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import nandev.urlshortener.urlshortener_api.dto.CreateLinkRequest;
import nandev.urlshortener.urlshortener_api.dto.CreateLinkResponse;
import nandev.urlshortener.urlshortener_api.model.Link;
import nandev.urlshortener.urlshortener_api.service.LinkService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
@RequiredArgsConstructor
public class LinkController {

    private final LinkService linkService;

    @PostMapping("/links")
    public ResponseEntity<CreateLinkResponse> createLink(@Valid @RequestBody CreateLinkRequest request) {
        Link linkShort = linkService.createShortUrl(request);
        CreateLinkResponse response = new CreateLinkResponse(linkShort);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{hash}")
    public ResponseEntity<Void> redirect(@PathVariable String hash) {
        String originalUrl = linkService.getLinkRedirect(hash);
        return ResponseEntity
                .status(HttpStatus.FOUND)
                .location(URI.create(originalUrl))
                .build();
    }
}
