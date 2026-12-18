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

import org.jsonschema2pojo.rules.*;

import static org.apache.commons.lang3.StringUtils.*;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import org.jsonschema2pojo.Jsonschema2Pojo;
import org.jsonschema2pojo.Schema;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.codemodel.JClassContainer;
import com.sun.codemodel.JType;
import com.sun.codemodel.JDefinedClass;

/**
 * Applies a JSON schema.
 *
 * @see <a
 *      href="http://tools.ietf.org/html/draft-zyp-json-schema-03#section-5">http://tools.ietf.org/html/draft-zyp-json-schema-03#section-5</a>
 */
final class NestedSchemaRule implements Rule<JClassContainer, JType> {

    private final NestedClassesRuleFactory ruleFactory;

    NestedSchemaRule(NestedClassesRuleFactory ruleFactory) {
        this.ruleFactory = ruleFactory;
    }

    /**
     * Applies this schema rule to take the required code generation steps.
     * <p>
     * At the root of a schema document this rule should be applied (schema
     * documents contain a schema), but also in many places within the document.
     * Each property of type "object" is itself defined by a schema, the items
     * attribute of an array is a schema, the additionalProperties attribute of
     * a schema is also a schema.
     * <p>
     * Where the schema value is a $ref, the ref URI is assumed to be applicable
     * as a URL (from which content will be read). Where the ref URI has been
     * encountered before, the root Java type created by that schema will be
     * re-used (generation steps won't be repeated).
     *
     * @param schema
     *            the schema within which this schema rule is being applied
     */
    @Override
    public JType apply(String nodeName, JsonNode schemaNode, JsonNode parent, JClassContainer generatableType, Schema schema) {

        if (schema != null && schema.isGenerated()) {
            return schema.getJavaType();
        }

        if (schemaNode.has("$ref")) {
            final Schema sourceRoot = schema == null ? null : schema.getGrandParent();
            final Schema parentSchema = null != schema ? schema.getParent() : null;
            final String nameFromRef = nameFromRef(schemaNode.get("$ref").asText());

            schema = ruleFactory.getSchemaStore().create(schema, schemaNode.get("$ref").asText(), ruleFactory.getGenerationConfig().getRefFragmentPathDelimiters());
            schemaNode = schema.getContent();

            if (schema.isGenerated()) {
                return schema.getJavaType();
            }

            // Establish the foreign document's owning class before generating its fragments.
            Schema targetRoot = schema.getGrandParent();
            if (targetRoot != schema && targetRoot != sourceRoot && !targetRoot.isGenerated()
                    && targetRoot.getId() != null
                    && (isObjectRoot(targetRoot.getContent())
                        || (isArrayRoot(targetRoot.getContent()) && schema.getId().getFragment() != null
                            && (schema.getId().getFragment().equals("/items")
                                || schema.getId().getFragment().startsWith("/items/"))))) {
                apply(Jsonschema2Pojo.getNodeName(targetRoot.getId().toString(), ruleFactory.getGenerationConfig()),
                        targetRoot.getContent(), null, generatableType.getPackage(), targetRoot);
                if (schema.isGenerated()) {
                    return schema.getJavaType();
                }
            }

            // Generate a missing lexical object ancestor before a forward reference
            // to its property. Avoid eagerly generating inheritance branches.
            java.util.List<NestedClassesRuleFactory.LexicalAncestor> ancestors = ruleFactory.lexicalAncestors(schema);
            for (int i = ancestors.size() - 1; i >= 0; i--) {
                NestedClassesRuleFactory.LexicalAncestor entry = ancestors.get(i);
                Schema ancestor = entry.schema();
                if (!ancestor.isGenerated() && (isObjectRoot(ancestor.getContent()) || isArrayRoot(ancestor.getContent()))
                        && !entry.isStructural()) {
                    apply(ruleFactory.ancestorName(ancestor), ancestor.getContent(), null,
                            generatableType.getPackage(), ancestor);
                    if (schema.isGenerated()) return schema.getJavaType();
                }
            }

            if (!Objects.equals(schema, parentSchema)) {
                return apply(nameFromRef != null ? nameFromRef : nodeName, schemaNode, parent, generatableType, schema);
            }
        }

        JType javaType;
        if (schemaNode.has("enum")) {
            javaType = ruleFactory.getEnumRule().apply(nodeName, schemaNode, parent,
                    ruleFactory.objectContainer(generatableType, schema), schema);
        } else {
            javaType = ruleFactory.getTypeRule().apply(nodeName, schemaNode, parent, generatableType, schema);
        }
        if (schemaNode.has("javaType") && javaType instanceof JDefinedClass) {
            BinaryNames.validate((JDefinedClass) javaType);
        }
        schema.setJavaTypeIfEmpty(javaType);

        return javaType;
    }

    private boolean isArrayRoot(JsonNode node) {
        return !node.has("$ref") && !node.has("existingJavaType")
                && "array".equals(NestedTypeRule.getTypeName(node));
    }

    private boolean isObjectRoot(JsonNode node) {
        return !node.has("$ref") && !node.has("enum") && !node.has("existingJavaType")
                && ("object".equals(NestedTypeRule.getTypeName(node)) || node.path("properties").size() > 0);
    }

    private String nameFromRef(String ref) {

        if ("#".equals(ref)) {
            return null;
        }

        String nameFromRef;
        if (!ref.contains("#")) {
            nameFromRef = Jsonschema2Pojo.getNodeName(ref, ruleFactory.getGenerationConfig());
        } else {
            String[] nameParts = split(ref, "/\\#");
            nameFromRef = nameParts[nameParts.length - 1];
        }

        try {
            // URLDecoder.decode(String, Charset) needs Java 10; the extension targets Java 8.
            return URLDecoder.decode(nameFromRef, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 is always supported", e);
        }
    }
}
