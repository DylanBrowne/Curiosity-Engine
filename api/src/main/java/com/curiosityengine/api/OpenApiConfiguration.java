package com.curiosityengine.api;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ProblemDetail;

/**
 * What the documentation says beyond what it reads from the controllers and records: the text on top, which also meets
 * what the OpenStreetMap license asks of it (ADR 0004, rules 7 and 8), and the body of an error.
 */
@Configuration
class OpenApiConfiguration {

    private static final String TEXT = """
            Reasons to go outside: the page of a place or topic, and random places worth a visit.

            Distances are straight lines, not ways by road.

            Every part of a page names its source and license. The names and descriptions of items, locations and the \
            distances in `nearby` are from Wikidata and covered by the page's `source`; other parts have their own. \
            A place in a part of the map has a `source` of its own for its name, description and location. \
            A client must show each source and license.

            `visit` holds everything that comes from OpenStreetMap, under the ODbL:
            [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright). `snapshotAt` says how old \
            the data is.

            Whoever wants the whole OpenStreetMap layer gets an export on request through the project's GitHub \
            page, <https://github.com/DylanBrowne/Curiosity-Engine>. The pipeline that makes it is public there too.
            """;

    @Bean
    OpenAPI openApi() {
        return new OpenAPI()
                .info(new Info().title("Curiosity Engine API").version("v1").description(TEXT))
                .components(new Components().addSchemas(ProblemDetail.class.getSimpleName(), problemDetail()));
    }

    /**
     * Written by hand: Spring's class has fields that our errors never send, and no descriptions. A test holds this
     * against a real error.
     */
    private static Schema<?> problemDetail() {
        return new ObjectSchema()
                .description("The body of an error.")
                .addProperty("title", new StringSchema().description("The name of the status, such as `Not Found`."))
                .addProperty("status", new IntegerSchema().description("The HTTP status, as a number."))
                .addProperty("detail", new StringSchema().description("What went wrong, in a sentence for a reader."))
                .required(List.of("title", "status", "detail"));
    }
}
