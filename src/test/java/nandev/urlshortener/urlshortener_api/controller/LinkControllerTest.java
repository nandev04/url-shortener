package nandev.urlshortener.urlshortener_api.controller;

import nandev.urlshortener.urlshortener_api.dto.CreateLinkRequest;
import nandev.urlshortener.urlshortener_api.exceptions.LinkNotFoundException;
import nandev.urlshortener.urlshortener_api.model.Link;
import nandev.urlshortener.urlshortener_api.service.LinkService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LinkController.class)
class LinkControllerTest {

    private static final String ORIGINAL_URL = "https://exemplo.com/uma/pagina";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LinkService linkService;

    @Test
    @DisplayName("POST /links devolve 201 com o link criado")
    void criaLinkComStatus201() throws Exception {
        Link criado = Link.builder()
                .hash("aBcD1234")
                .originalUrl(ORIGINAL_URL)
                .createdAt(Instant.parse("2026-12-01T10:15:30Z"))
                .build();
        when(linkService.createShortUrl(any(CreateLinkRequest.class))).thenReturn(criado);

        mockMvc.perform(post("/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + ORIGINAL_URL + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.link.hash").value("aBcD1234"))
                .andExpect(jsonPath("$.link.originalUrl").value(ORIGINAL_URL));
    }

    @Test
    @DisplayName("POST /links devolve 400 quando a URL é inválida, sem chamar o service")
    void rejeitaUrlInvalida() throws Exception {
        mockMvc.perform(post("/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"nao-e-uma-url\"}"))
                .andExpect(status().isBadRequest());

        verify(linkService, never()).createShortUrl(any());
    }

    @Test
    @DisplayName("POST /links devolve 400 quando a URL vem vazia")
    void rejeitaUrlVazia() throws Exception {
        mockMvc.perform(post("/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"\"}"))
                .andExpect(status().isBadRequest());

        verify(linkService, never()).createShortUrl(any());
    }

    @Test
    @DisplayName("GET /{hash} devolve 302 com a URL original no header Location")
    void redirecionaParaUrlOriginal() throws Exception {
        when(linkService.getLinkRedirect("aBcD1234")).thenReturn(ORIGINAL_URL);

        mockMvc.perform(get("/aBcD1234"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", ORIGINAL_URL));
    }

    @Test
    @DisplayName("GET /{hash} devolve 404 em ProblemDetail quando o link não existe")
    void devolve404QuandoLinkNaoExiste() throws Exception {
        when(linkService.getLinkRedirect("naoExist")).thenThrow(new LinkNotFoundException());

        mockMvc.perform(get("/naoExist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Recurso não encontrado"))
                .andExpect(jsonPath("$.status").value(404));
    }
}
