package nandev.urlshortener.urlshortener_api.service;

import nandev.urlshortener.urlshortener_api.dto.CreateLinkRequest;
import nandev.urlshortener.urlshortener_api.exceptions.LinkNotFoundException;
import nandev.urlshortener.urlshortener_api.model.Link;
import nandev.urlshortener.urlshortener_api.repository.LinkRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LinkServiceImplTest {

    private static final String ORIGINAL_URL = "https://exemplo.com/uma/pagina";

    @Mock
    private LinkRepository linkRepository;

    @InjectMocks
    private LinkServiceImpl linkService;

    @Test
    @DisplayName("createShortUrl gera hash de 8 caracteres no charset base62")
    void geraHashBase62DeOitoCaracteres() {
        Link link = linkService.createShortUrl(new CreateLinkRequest(ORIGINAL_URL));

        assertThat(link.getHash())
                .hasSize(8)
                .matches("[0-9A-Za-z]{8}");
    }

    @Test
    @DisplayName("createShortUrl persiste o link com a URL recebida e createdAt preenchido")
    void persisteLinkComDadosDaRequest() {
        Instant antes = Instant.now();

        Link retornado = linkService.createShortUrl(new CreateLinkRequest(ORIGINAL_URL));

        ArgumentCaptor<Link> captor = ArgumentCaptor.forClass(Link.class);
        verify(linkRepository).save(captor.capture());
        Link salvo = captor.getValue();

        assertThat(salvo).isSameAs(retornado);
        assertThat(salvo.getOriginalUrl()).isEqualTo(ORIGINAL_URL);
        assertThat(salvo.getHash()).isNotBlank();
        assertThat(salvo.getCreatedAt()).isNotNull().isAfterOrEqualTo(antes);
    }

    @Test
    @DisplayName("createShortUrl gera hashes distintos em chamadas sucessivas")
    void geraHashesDistintos() {
        int chamadas = 500;
        Set<String> hashes = new HashSet<>();

        for (int i = 0; i < chamadas; i++) {
            hashes.add(linkService.createShortUrl(new CreateLinkRequest(ORIGINAL_URL)).getHash());
        }

        assertThat(hashes).hasSize(chamadas);
    }

    @Test
    @DisplayName("getLinkRedirect devolve a URL original quando o hash existe")
    void devolveUrlOriginalQuandoHashExiste() {
        Link existente = Link.builder()
                .hash("aBcD1234")
                .originalUrl(ORIGINAL_URL)
                .createdAt(Instant.now())
                .build();
        when(linkRepository.findById("aBcD1234")).thenReturn(Optional.of(existente));

        String url = linkService.getLinkRedirect("aBcD1234");

        assertThat(url).isEqualTo(ORIGINAL_URL);
        verify(linkRepository, never()).save(existente);
    }

    @Test
    @DisplayName("getLinkRedirect lança LinkNotFoundException quando o hash não existe")
    void lancaExcecaoQuandoHashNaoExiste() {
        when(linkRepository.findById("naoExist")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> linkService.getLinkRedirect("naoExist"))
                .isInstanceOf(LinkNotFoundException.class)
                .hasMessageContaining("Link não encontrado");
    }
}
