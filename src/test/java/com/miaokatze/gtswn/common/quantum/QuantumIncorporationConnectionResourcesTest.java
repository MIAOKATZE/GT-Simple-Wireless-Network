// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

import com.google.gson.JsonParser;

public class QuantumIncorporationConnectionResourcesTest {

    private static final String QUEST_KEY = "betterquesting.quest.R1RXTgAAAAAAAAAAAAAADg.desc=";

    @Test
    public void bothLanguagesDescribeIncorporationCostAndCableBoundary() throws Exception {
        String english = description("en_US");
        String chinese = description("zh_CN");
        assertTrue(english.contains("Alt + right-click"));
        assertTrue(english.contains("1 Quantum Incorporation Anchor"));
        assertTrue(english.contains("50 AE/t"));
        assertTrue(english.contains("disconnects from regular ME cables"));
        assertTrue(english.contains("use Quantum Nodes for cable-mounted panels and buses"));
        assertTrue(chinese.contains("Alt + 右击"));
        assertTrue(chinese.contains("1 个量子并入锚点"));
        assertTrue(chinese.contains("50 AE/t"));
        assertTrue(chinese.contains("断开它原本连着的普通 ME 线"));
        assertTrue(chinese.contains("线上的面板和总线仍须走量子节点"));
    }

    @Test
    public void defaultQuestDescriptionMatchesEnglishLocalizationExactly() throws Exception {
        String json = resource(
            "assets/gtswn/bqquests/Quests/GTSimpleWireless-R1RXTgAAAAAAAAAAAAAAAQ==/"
                + "QuantumIncorpora-R1RXTgAAAAAAAAAAAAAADg==.json");
        String fallback = new JsonParser().parse(json)
            .getAsJsonObject()
            .getAsJsonObject("properties:10")
            .getAsJsonObject("betterquesting:10")
            .get("desc:8")
            .getAsString();
        assertEquals(description("en_US").replace("%n", "\n"), fallback);
    }

    private static String description(String locale) throws Exception {
        for (String line : resource("assets/gtswn/lang/" + locale + ".lang").split("\r?\n"))
            if (line.startsWith(QUEST_KEY)) return line.substring(QUEST_KEY.length());
        throw new AssertionError("Missing incorporation quest localization: " + locale);
    }

    private static String resource(String path) throws Exception {
        try (InputStream input = QuantumIncorporationConnectionResourcesTest.class.getClassLoader()
            .getResourceAsStream(path)) {
            assertNotNull(path, input);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
