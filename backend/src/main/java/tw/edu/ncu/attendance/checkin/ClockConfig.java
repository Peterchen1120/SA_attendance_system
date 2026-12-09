package tw.edu.ncu.attendance.checkin;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 簽到時間一律由伺服器產生（不採用手機傳來的時間），時區固定台北。
 * 做成 Bean 是為了測試時可以換成固定時間。
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of("Asia/Taipei"));
    }
}
