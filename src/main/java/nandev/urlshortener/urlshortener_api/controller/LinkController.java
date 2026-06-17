package nandev.urlshortener.urlshortener_api.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import nandev.urlshortener.urlshortener_api.dtos.LinkRequest;
import nandev.urlshortener.urlshortener_api.dtos.LinkResponse;
import nandev.urlshortener.urlshortener_api.model.Link;
import nandev.urlshortener.urlshortener_api.service.LinkService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/links")
@RequiredArgsConstructor
public class LinkController {

    private final LinkService linkService;

    @PostMapping
    public ResponseEntity<String> createLink(@Valid @RequestBody LinkRequest request) {
        Link linkShort = linkService.createShortUrl(request);
        System.out.println(linkShort);
        return ResponseEntity.status(HttpStatus.CREATED).body("Ok");
    }
}
