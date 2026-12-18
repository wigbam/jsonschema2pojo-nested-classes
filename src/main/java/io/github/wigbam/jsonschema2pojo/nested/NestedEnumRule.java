package io.github.wigbam.jsonschema2pojo.nested;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.codemodel.JClass;
import com.sun.codemodel.JClassContainer;
import com.sun.codemodel.JDefinedClass;
import org.jsonschema2pojo.rules.EnumRule;
import org.jsonschema2pojo.rules.RuleFactory;
import java.util.ArrayList;
import java.util.List;

/** Reuses the upstream enum implementation but avoids enclosing-name collisions. */
final class NestedEnumRule extends EnumRule {
    NestedEnumRule(RuleFactory factory) { super(factory); }

    @Override
    protected String getEnumName(String nodeName, JsonNode node, JClassContainer container) {
        String name = super.getEnumName(nodeName, node, container);
        List<String> reserved = new ArrayList<>();
        container.classes().forEachRemaining(c -> reserved.add(c.name()));
        for (JClass c = container instanceof JDefinedClass ? (JDefinedClass) container : null;
             c != null; c = c.outer()) {
            reserved.add(c.name());
        }
        return makeUnique(name, reserved);
    }
}
