package ru.kinobroni.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import ru.kinobroni.config.AdminSecurityConfiguration;

@WebMvcTest(HomeController.class)
@Import(AdminSecurityConfiguration.class)
class HomeControllerTest {

    @Autowired private MockMvc mockMvc;

    @Test
    void displaysHomePage() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("index"))
                .andExpect(
                        content()
                                .string(
                                        org.hamcrest.Matchers.containsString(
                                                "<main id=\"main-content\" class=\"container flex-grow-1 pb-5\"")))
                .andExpect(
                        content()
                                .string(
                                        org.hamcrest.Matchers.not(
                                                org.hamcrest.Matchers.containsString("<footer"))))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("КиноБрони")));
    }
}
