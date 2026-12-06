package ru.kinobroni.web.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import ru.kinobroni.PostgresTestConfiguration;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@AutoConfigureMockMvc
@Transactional
@WithMockUser(roles = "ADMIN")
class AdminHallApiIntegrationTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Test
    void createsEditsArchivesAndRestoresHallThroughApi() throws Exception {
        String created = mvc.perform(post("/api/admin/halls").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Новый зал\",\"seatsPerRow\":[2,1]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rows.length()").value(2))
                .andExpect(jsonPath("$.rows[0].seats.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(created).get("hall").get("id").asLong();

        String updated = "{\"name\":\"Обновлённый зал\",\"seatsPerRow\":[3,1]}";
        mvc.perform(put("/api/admin/halls/" + id).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(updated))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/halls/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.hall.name").value("Обновлённый зал"))
                .andExpect(jsonPath("$.rows[0].seats.length()").value(3));
        mvc.perform(delete("/api/admin/halls/" + id).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/halls/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.hall.archived").value(true))
                .andExpect(jsonPath("$.rows[0].seats.length()").value(3));
        mvc.perform(put("/api/admin/halls/" + id).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(updated))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/admin/halls")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/admin/halls").param("includeArchived", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(post("/api/admin/halls/" + id + "/restore").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(false))
                .andExpect(jsonPath("$.editingLocked").value(false));
        mvc.perform(get("/api/admin/halls/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].seats.length()").value(3));
        mvc.perform(get("/api/admin/halls")).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
    }
}
