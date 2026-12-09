package tw.edu.ncu.attendance;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 程式進入點。這個檔案已經完成，不用改。
 *
 * @ConfigurationPropertiesScan 會自動找到 PortalProperties，
 * 把 application.properties 裡 portal.* 的設定值塞進去。
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AttendanceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AttendanceApplication.class, args);
    }
}
