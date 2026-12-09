package tw.edu.ncu.attendance.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 後端提供前端檔案：只開放指定路徑，repo 其他檔案讀不到。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FrontendConfigTest {

    @Autowired MockMvc mvc;

    @Test
    void rootForwardsToApp() throws Exception {
        mvc.perform(get("/")).andExpect(forwardedUrl("/app.html"));
        mvc.perform(get("/app.html")).andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("js/app.js")));
    }

    @Test
    void frontendAssetsAreServed() throws Exception {
        mvc.perform(get("/js/app.js")).andExpect(status().isOk());
        mvc.perform(get("/css/app.css")).andExpect(status().isOk());
        mvc.perform(get("/data/ncu-buildings.json")).andExpect(status().isOk());
        mvc.perform(get("/index.html")).andExpect(status().isOk());
    }

    @Test
    void otherRepoFilesAreNotServed() throws Exception {
        mvc.perform(get("/README.md")).andExpect(status().isNotFound());
        mvc.perform(get("/backend/pom.xml")).andExpect(status().isNotFound());
        mvc.perform(get("/js/../README.md")).andExpect(status().is4xxClientError());
    }

    @Test
    void loginOptionsTellWhichButtonsToShow() throws Exception {
        mvc.perform(get("/auth/options"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.portalConfigured").value(true))
                .andExpect(jsonPath("$.demoLoginEnabled").value(false));
    }
}
