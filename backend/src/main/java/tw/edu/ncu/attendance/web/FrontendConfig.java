package tw.edu.ncu.attendance.web;

import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 由後端直接提供前端檔案，讓前端和 API 在同一個網址（http://localhost:8080），
 * 登入的 cookie 才帶得過去，也不用設定 CORS。
 *
 * 只開放這幾個路徑，repo 裡其他檔案（例如 backend/ 的原始碼）不會被讀到：
 *   /            → app.html（連線版，接後端 API）
 *   /app.html、/index.html（介面原型）
 *   /css/**、/js/**、/data/**
 *
 * 前端檔案在 repo 根目錄，預設從 backend/ 的上一層讀取，可用 app.frontend-dir 修改。
 */
@Configuration
public class FrontendConfig implements WebMvcConfigurer {

    private final String root;

    public FrontendConfig(@Value("${app.frontend-dir:..}") String frontendDir) {
        String uri = Path.of(frontendDir).toAbsolutePath().normalize().toUri().toString();
        this.root = uri.endsWith("/") ? uri : uri + "/";
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/app.html", "/index.html").addResourceLocations(root);
        registry.addResourceHandler("/css/**").addResourceLocations(root + "css/");
        registry.addResourceHandler("/js/**").addResourceLocations(root + "js/");
        registry.addResourceHandler("/data/**").addResourceLocations(root + "data/");
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/").setViewName("forward:/app.html");
    }
}
