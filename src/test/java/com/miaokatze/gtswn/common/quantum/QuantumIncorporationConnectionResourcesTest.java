// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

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
        assertTrue(
            resource("assets/gtswn/tooltip/en_US.json").contains("Cable parts cannot be incorporated individually"));
        assertTrue(resource("assets/gtswn/tooltip/zh_CN.json").contains("线缆部件不能单独并入"));
        String english = description("en_US");
        String chinese = description("zh_CN");
        assertTrue(english.contains("Alt + right-click"));
        assertTrue(english.contains("1 anchor"));
        assertTrue(english.contains("50 AE/t"));
        assertTrue(english.contains("never refunded"));
        assertTrue(english.contains("full AE block or ME-capable GT hatch"));
        assertTrue(chinese.contains("Alt + 右键"));
        assertTrue(chinese.contains("1 枚锚点"));
        assertTrue(chinese.contains("50 AE/t"));
        assertTrue(chinese.contains("撤回不退"));
        assertTrue(chinese.contains("完整 AE 方块或 ME 仓室"));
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
