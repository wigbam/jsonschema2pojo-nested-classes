/**
 * Copyright © 2010-2020 Nokia
 * Modified for jsonschema2pojo-nested-classes from upstream 1.3.3 and PR #1380.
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

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import org.jsonschema2pojo.Schema;
import org.jsonschema2pojo.rules.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.codemodel.JClassContainer;
import com.sun.codemodel.JDefinedClass;
import com.sun.codemodel.JType;

/**
 * Applies the "type" schema rule.
 *
 * @see <a href=
 *      "http://tools.ietf.org/html/draft-zyp-json-schema-03#section-5.1">http:/
 *      /tools.ietf.org/html/draft-zyp-json-schema-03#section-5.1</a>
 */
final class NestedTypeRule implements Rule<JClassContainer, JType> {

    private static final String DEFAULT_TYPE_NAME = "any";

    private final NestedClassesRuleFactory ruleFactory;

    NestedTypeRule(NestedClassesRuleFactory ruleFactory) {
        this.ruleFactory = ruleFactory;
    }

    /**
     * Applies this schema rule to take the required code generation steps.
     * <p>
     * When applied, this rule reads the details of the given node to determine the
     * appropriate Java type to return. This may be a newly generated type, it may
     * be a primitive type or other type such as {@link java.lang.String} or
     * {@link java.lang.Object}.
     * <p>
     * JSON schema types and their Java type equivalent:
     * <ul>
     * <li>"type":"any" =&gt; {@link java.lang.Object}
     * <li>"type":"array" =&gt; Either {@link java.util.Set} or
     * {@link java.util.List}, see {@link ArrayRule}
     * <li>"type":"boolean" =&gt; <code>boolean</code>
     * <li>"type":"integer" =&gt; <code>int</code>
     * <li>"type":"null" =&gt; {@link java.lang.Object}
     * <li>"type":"number" =&gt; <code>double</code>
     * <li>"type":"object" =&gt; Generated type (see {@link ObjectRule})
     * <li>"type":"string" =&gt; {@link java.lang.String} (or alternative based on
     * presence of "format", see {@link FormatRule})
     * </ul>
     *
     * @param nodeName
     *            the name of the node for which this "type" rule applies
     * @param node
     *            the node for which this "type" rule applies
     * @param parent
     *            the parent node
     * @param jClassContainer
     *            the package into which any newly generated type may be placed
     * @return the Java type which, after reading the details of the given schema
     *         node, most appropriately matches the "type" specified
     */
    @Override
    public JType apply(String nodeName, JsonNode node, JsonNode parent, JClassContainer jClassContainer, Schema schema) {

        String propertyTypeName = getTypeName(node);

        JType type;
        if (propertyTypeName.equals("object") || node.path("properties").size() > 0) {
            JClassContainer container = ruleFactory.objectContainer(jClassContainer, schema);
            if (!(container instanceof JDefinedClass) || node.has("javaType") || node.has("existingJavaType")) {
                return ruleFactory.upstreamTypeRule().apply(nodeName, node, parent, jClassContainer.getPackage(), schema);
            }
            type = new NestedObjectRule(ruleFactory, new org.jsonschema2pojo.util.ParcelableHelper(), ruleFactory.getReflectionHelper()).apply(nodeName, node, parent, container, schema);
        } else if (propertyTypeName.equals("array") && !node.has("existingJavaType")) {
            type = new NestedArrayRule(ruleFactory).apply(nodeName, node, parent, jClassContainer, schema);
        } else {
            return ruleFactory.upstreamTypeRule().apply(nodeName, node, parent, jClassContainer.getPackage(), schema);
        }

        // Only object/array dispatch reaches here; scalar media handling stays upstream.
        if (!node.has("javaType") && node.has("format")) {
            type = ruleFactory.getFormatRule().apply(nodeName, node.get("format"), node, type, schema);
        }

        return type;
    }

    static String getTypeName(JsonNode node) {
        if (node.has("type")) {
            final JsonNode typeNode = node.get("type");
            if (typeNode.isArray() && typeNode.size() > 0) {
                final List<String> typeValues = StreamSupport.stream(typeNode.spliterator(), false).map(JsonNode::asText).filter(n -> !"null".equals(n)).collect(Collectors.toList());

                if (typeValues.size() == 1) {
                    return typeValues.get(0);
                }
            } else if (typeNode.isTextual()) {
                return typeNode.asText();
            }
        }

        return DEFAULT_TYPE_NAME;
    }

}
