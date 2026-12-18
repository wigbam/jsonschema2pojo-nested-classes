package io.github.wigbam.jsonschema2pojo.nested;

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

    Rule<JClassContainer, JType> upstreamTypeRule() { return super.getTypeRule(); }

    JClassContainer objectContainer(JClassContainer candidate, Schema schema) {
        if (schema == null || schema.getParent() == schema) return candidate.getPackage();
        JType root = schema.getGrandParent().getJavaType();
        if (root instanceof JDefinedClass) {
            JDefinedClass owner = (JDefinedClass) root;
            if (candidate instanceof JDefinedClass) {
                for (JClass c = (JDefinedClass) candidate; c != null; c = c.outer()) {
                    if (c == owner) return candidate;
                }
            }
            return owner;
        }
        // No established owner for a root array or unresolved foreign fragment.
        return candidate.getPackage();
    }
}
