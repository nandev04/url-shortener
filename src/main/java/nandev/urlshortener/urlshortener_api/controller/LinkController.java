package nandev.urlshortener.urlshortener_api.controller;

import lombok.RequiredArgsConstructor;
import nandev.urlshortener.urlshortener_api.model.LinkRequest;
import nandev.urlshortener.urlshortener_api.service.LinkService;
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
    public String createLink(@RequestBody LinkRequest request) {
        return linkService.generateHash();
    }
}
