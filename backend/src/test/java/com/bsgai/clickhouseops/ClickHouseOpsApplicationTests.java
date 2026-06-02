package com.bsgai.clickhouseops;

import com.bsgai.clickhouseops.support.MySqlContainerSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ClickHouseOpsApplicationTests extends MySqlContainerSupport {

    @Test
    void contextLoads() {
    }
}
