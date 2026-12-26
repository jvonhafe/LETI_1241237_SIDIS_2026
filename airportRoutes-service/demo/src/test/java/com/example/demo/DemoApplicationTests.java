package com.example.demo;

import com.aisafe.AisafeApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(classes = AisafeApplication.class)
@ActiveProfiles("test")
class DemoApplicationTests {

    @Test
    void contextLoads() {
    }
}
