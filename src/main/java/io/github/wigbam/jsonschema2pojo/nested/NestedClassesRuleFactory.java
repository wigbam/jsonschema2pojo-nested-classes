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

import java.util.ArrayList;
import java.util.List;

import org.jsonschema2pojo.Annotator;
import org.jsonschema2pojo.GenerationConfig;
import org.jsonschema2pojo.Schema;
import org.jsonschema2pojo.SchemaStore;
import org.jsonschema2pojo.rules.Rule;
import org.jsonschema2pojo.rules.RuleFactory;
import org.jsonschema2pojo.util.MakeUniqueClassName;
import org.jsonschema2pojo.util.NameHelper;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.codemodel.JClass;
import com.sun.codemodel.JClassContainer;
import com.sun.codemodel.JDefinedClass;
import com.sun.codemodel.JPackage;
import com.sun.codemodel.JType;

/**
 * A jsonschema2pojo {@link RuleFactory} that generates inline object subschemas
 * as {@code public static} nested classes of the class that lexically encloses
 * them, instead of as top-level classes.
 * <p>
 * Select it with the {@code customRuleFactory} setting of the Maven or Gradle
 * plugin, the {@code --custom-rule-factory} CLI option, or pass an instance to
 * {@link org.jsonschema2pojo.SchemaMapper}. Document roots, schemas with an
 * explicit {@code javaType} or {@code existingJavaType}, and all non-object
 * types keep their upstream behaviour.
 * <p>
 * The class may be extended to combine nesting with other customisations.
 * Subclasses that override {@link #getSchemaRule()}, {@link #getTypeRule()} or
 * {@link #getEnumRule()} without delegating to this class disable nesting for
 * the schemas those rules handle.
 */
public class NestedClassesRuleFactory extends RuleFactory {

    // Upstream ObjectRule still creates root classes. Extend its normal name
    // helper so a later root cannot reuse an already-generated nested binary name.
    @Override
    public NameHelper getNameHelper() {
        GenerationConfig config = getGenerationConfig();
        return new NameHelper(config) {
            @Override
            public String getUniqueClassName(String nodeName, JsonNode node, JPackage pkg) {
                String name = super.getUniqueClassName(nodeName, node, pkg);
                while (BinaryNames.objectTaken(pkg, name, config)) {
                    name = MakeUniqueClassName.makeUnique(name);
                }
                return name;
            }
        };
    }

    /**
     * Creates a factory with upstream defaults:
     * {@link org.jsonschema2pojo.DefaultGenerationConfig}, the Jackson 2 annotator
     * and a new {@link SchemaStore}. The jsonschema2pojo build plugins use this
     * constructor and then apply their own configuration.
     */
    public NestedClassesRuleFactory() {
        super();
    }

    /**
     * Creates a factory with explicit settings, for direct use with
     * {@link org.jsonschema2pojo.SchemaMapper}.
     *
     * @param config
     *            the generation configuration
     * @param annotator
     *            the annotator that adds JSON library annotations to generated
     *            types
     * @param schemaStore
     *            the store that resolves and caches schemas for one generation
     *            session
     */
    public NestedClassesRuleFactory(GenerationConfig config, Annotator annotator, SchemaStore schemaStore) {
        super(config, annotator, schemaStore);
    }

    /**
     * {@inheritDoc} Places referenced and inline schemas in their lexical owner.
     */
    @Override
    public Rule<JClassContainer, JType> getSchemaRule() {
        return new NestedSchemaRule(this);
    }

    /** {@inheritDoc} Generates inline object schemas as static nested classes. */
    @Override
    public Rule<JClassContainer, JType> getTypeRule() {
        return new NestedTypeRule(this);
    }

    /**
     * {@inheritDoc} Avoids enum names that clash with the enclosing or sibling
     * classes.
     */
    @Override
    public Rule<JClassContainer, JType> getEnumRule() {
        return new NestedEnumRule(this);
    }

    Rule<JClassContainer, JType> upstreamTypeRule() {
        return super.getTypeRule();
    }

    /**
     * SchemaStore parents are document roots, not lexical ancestors. Recover
     * enclosing object schemas from JSON pointer paths instead of placing a
     * referenced type in whichever class happened to request it.
     */
    static final class LexicalAncestor {
        private final Schema schema;
        private final String keyword;

        LexicalAncestor(Schema schema, String keyword) {
            this.schema = schema;
            this.keyword = keyword;
        }

        Schema schema() {
            return schema;
        }

        String keyword() {
            return keyword;
        }

        boolean isStructural() {
            return keyword.equals("items") || keyword.equals("extends");
        }
    }

    List<LexicalAncestor> lexicalAncestors(Schema schema) {
        List<LexicalAncestor> ancestors = new ArrayList<>();
        if (schema == null || schema.getId() == null)
            return ancestors;
        String fragment = schema.getId().getFragment();
        if (fragment == null || !fragment.startsWith("/"))
            return ancestors;
        Schema document = schema.getGrandParent();
        String[] tokens = fragment.substring(1).split("/", -1);
        StringBuilder path = new StringBuilder();
        // Parse the pointer from the root, consuming property/definition names
        // as data even when they happen to equal a schema keyword.
        for (int i = 0; i < tokens.length; i++) {
            String keyword = tokens[i];
            path.append('/').append(keyword);
            switch (keyword) {
                case "properties":
                case "definitions":
                case "$defs":
                case "patternProperties":
                    if (++i >= tokens.length)
                        return new ArrayList<>();
                    path.append('/').append(tokens[i]);
                    break;
                case "items":
                case "additionalProperties":
                case "extends":
                    break;
                default:
                    return new ArrayList<>();
            }
            if (i < tokens.length - 1) {
                ancestors.add(0, new LexicalAncestor(getSchemaStore().create(document, "#" + path, getGenerationConfig().getRefFragmentPathDelimiters()), keyword));
            }
        }
        return ancestors;
    }

    JClassContainer objectContainer(JClassContainer candidate, Schema schema) {
        if (schema == null || schema.getParent() == schema)
            return candidate.getPackage();
        for (LexicalAncestor ancestor : lexicalAncestors(schema)) {
            JType type = ancestor.schema().getJavaType();
            if (type instanceof JDefinedClass)
                return (JDefinedClass) type;
        }
        JType root = schema.getGrandParent().getJavaType();
        if (root instanceof JDefinedClass) {
            JDefinedClass owner = (JDefinedClass) root;
            // Non-pointer fragment syntax remains supported by upstream.
            if (schema.getId() != null && schema.getId().getFragment() != null && !schema.getId().getFragment().startsWith("/") && candidate instanceof JDefinedClass) {
                for (JClass c = (JDefinedClass) candidate; c != null; c = c.outer()) {
                    if (c == owner)
                        return candidate;
                }
            }
            return owner;
        }
        return candidate.getPackage();
    }

    /** Schema name of a lexical ancestor, decoded from its JSON pointer. */
    String ancestorName(Schema schema) {
        String fragment = schema.getId().getFragment();
        String token = fragment.substring(fragment.lastIndexOf('/') + 1);
        return token.replace("~1", "/").replace("~0", "~");
    }
}
