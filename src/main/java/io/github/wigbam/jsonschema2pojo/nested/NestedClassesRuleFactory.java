package io.github.wigbam.jsonschema2pojo.nested;

import java.util.ArrayList;
import java.util.List;
import com.sun.codemodel.JClass;
import com.sun.codemodel.JClassContainer;
import com.sun.codemodel.JDefinedClass;
import com.sun.codemodel.JType;
import org.jsonschema2pojo.Annotator;
import org.jsonschema2pojo.GenerationConfig;
import org.jsonschema2pojo.Schema;
import org.jsonschema2pojo.SchemaStore;
import org.jsonschema2pojo.rules.Rule;
import org.jsonschema2pojo.rules.RuleFactory;

/** Generates inline objects as public static nested classes. */
public final class NestedClassesRuleFactory extends RuleFactory {
    public NestedClassesRuleFactory() { super(); }
    public NestedClassesRuleFactory(GenerationConfig config, Annotator annotator, SchemaStore schemaStore) {
        super(config, annotator, schemaStore);
    }
    @Override public Rule<JClassContainer, JType> getSchemaRule() { return new NestedSchemaRule(this); }
    @Override public Rule<JClassContainer, JType> getTypeRule() { return new NestedTypeRule(this); }

    @Override public Rule<JClassContainer, JType> getEnumRule() { return new NestedEnumRule(this); }

    Rule<JClassContainer, JType> upstreamTypeRule() { return super.getTypeRule(); }

    /**
     * SchemaStore parents are document roots, not lexical ancestors.
     * Recover enclosing object schemas from JSON pointer paths instead of
     * placing a referenced type in whichever class happened to request it.
     */
    List<Schema> lexicalAncestors(Schema schema) {
        List<Schema> ancestors = new ArrayList<>();
        if (schema == null || schema.getId() == null) return ancestors;
        String fragment = schema.getId().getFragment();
        if (fragment == null || !fragment.startsWith("/")) return ancestors;
        Schema document = schema.getGrandParent();
        String[] tokens = fragment.substring(1).split("/", -1);
        StringBuilder path = new StringBuilder();
        // Parse the pointer from the root, consuming property/definition names
        // as data even when they happen to equal a schema keyword.
        for (int i = 0; i < tokens.length; i++) {
            String keyword = tokens[i];
            path.append('/').append(keyword);
            switch (keyword) {
                case "properties", "definitions", "$defs", "patternProperties" -> {
                    if (++i >= tokens.length) return new ArrayList<>();
                    path.append('/').append(tokens[i]);
                }
                case "items", "additionalProperties", "extends" -> { }
                default -> { return new ArrayList<>(); }
            }
            if (i < tokens.length - 1) {
                ancestors.add(0, getSchemaStore().create(document, "#" + path,
                        getGenerationConfig().getRefFragmentPathDelimiters()));
            }
        }
        return ancestors;
    }

    JClassContainer objectContainer(JClassContainer candidate, Schema schema) {
        if (schema == null || schema.getParent() == schema) return candidate.getPackage();
        for (Schema ancestor : lexicalAncestors(schema)) {
            if (ancestor.getJavaType() instanceof JDefinedClass owner) return owner;
        }
        JType root = schema.getGrandParent().getJavaType();
        if (root instanceof JDefinedClass owner) {
            // Non-pointer fragment syntax remains supported by upstream.
            if (schema.getId() != null && schema.getId().getFragment() != null
                    && !schema.getId().getFragment().startsWith("/")
                    && candidate instanceof JDefinedClass) {
                for (JClass c = (JDefinedClass) candidate; c != null; c = c.outer()) {
                    if (c == owner) return candidate;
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
