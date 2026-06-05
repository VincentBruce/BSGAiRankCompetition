package com.bsgai.clickhouseops.service.cluster.create;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

@Component
public class ClusterSensitiveValueGenerator {

    private static final char[] PASSWORD_CHARS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-".toCharArray();
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final int PASSWORD_LENGTH = 32;
    private static final int AES_HEX_LENGTH = 32;

    private final SecureRandom random;

    public ClusterSensitiveValueGenerator() {
        this(new SecureRandom());
    }

    ClusterSensitiveValueGenerator(SecureRandom random) {
        this.random = random;
    }

    public String generateInitialPassword() {
        char[] value = new char[PASSWORD_LENGTH];
        for (int index = 0; index < value.length; index++) {
            value[index] = PASSWORD_CHARS[random.nextInt(PASSWORD_CHARS.length)];
        }
        return new String(value);
    }

    public String generateUnitAgentAesKey() {
        byte[] bytes = new byte[AES_HEX_LENGTH / 2];
        random.nextBytes(bytes);
        char[] value = new char[AES_HEX_LENGTH];
        for (int index = 0; index < bytes.length; index++) {
            int unsigned = bytes[index] & 0xff;
            value[index * 2] = HEX[unsigned >>> 4];
            value[index * 2 + 1] = HEX[unsigned & 0x0f];
        }
        return new String(value);
    }
}
