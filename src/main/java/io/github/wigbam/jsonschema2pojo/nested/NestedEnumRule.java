/**
 * Copyright © 2026 Stepan Kolesnik
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.wigbam.jsonschema2pojo.nested;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.codemodel.JClassContainer;
import org.jsonschema2pojo.rules.EnumRule;
import org.jsonschema2pojo.rules.RuleFactory;

/** Reuses the upstream enum implementation but avoids enclosing-name collisions. */
final class NestedEnumRule extends EnumRule {
    private final RuleFactory ruleFactory;

    NestedEnumRule(RuleFactory factory) {
        super(factory);
        this.ruleFactory = factory;
    }

    @Override
    protected String getEnumName(String nodeName, JsonNode node, JClassContainer container) {
        String name = super.getEnumName(nodeName, node, container);
        // Same rule as nested classes: compare case-insensitively (Outer$Name.class files).
        while (NestedObjectRule.nameTaken(container, name)) {
            String next = name + "_";
            ruleFactory.getLogger().warn("Enum name " + name + " already used; trying to replace it with " + next);
            name = next;
        }
        return name;
    }
}
