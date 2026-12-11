package de.tum.cit.hestia.teaching.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.tum.cit.hestia.teaching.dto.SkeletonBlockDto;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.core.ParameterizedTypeReference;

/** The Workshopper converters bind model replies as leniently as they did with Jackson 2. */
class LlmServiceReplyMapperTest {

    private final BeanOutputConverter<List<SkeletonBlockDto>> converter =
            new BeanOutputConverter<>(new ParameterizedTypeReference<List<SkeletonBlockDto>>() {},
                    LlmService.REPLY_MAPPER);

    @Test
    void aBlockWithoutLgIndexReadsAsZero() {
        // ARRIVE and BREAK target no learning goal; models leave lgIndex out or send null.
        List<SkeletonBlockDto> blocks = converter.convert("""
                [{"phase": "ARRIVE", "duration": 5, "title": "Ankommen"},
                 {"phase": "BREAK", "lgIndex": null, "duration": null, "title": "Pause"},
                 {"phase": "EXPLORE", "lgIndex": 2, "duration": 20, "title": "Erkunden", "extra": true}]
                """);

        assertThat(blocks).extracting(SkeletonBlockDto::lgIndex).containsExactly(0, 0, 2);
        assertThat(blocks).extracting(SkeletonBlockDto::duration).containsExactly(5, 0, 20);
    }

    @Test
    void textAfterTheJsonIsIgnored() {
        List<SkeletonBlockDto> blocks = converter.convert("""
                [{"phase": "ARRIVE", "lgIndex": 0, "duration": 5, "title": "Ankommen"}]
                Viel Erfolg mit dem Workshop!
                """);

        assertThat(blocks).singleElement().extracting(SkeletonBlockDto::title).isEqualTo("Ankommen");
    }
}
