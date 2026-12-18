package io.github.wigbam.jsonschema2pojo.nested;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.codemodel.JClass;
import com.sun.codemodel.JCodeModel;
import com.sun.codemodel.JDefinedClass;
import com.sun.codemodel.JMod;
import org.jsonschema2pojo.Schema;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NestedRulesTest {
    private final NestedClassesRuleFactory factory = new NestedClassesRuleFactory();
    private final ObjectMapper json = new ObjectMapper();
    private final JCodeModel model = new JCodeModel();

    private JsonNode node(String text) throws Exception { return json.readTree(text); }

    @Test void rootAndUnknownOwnerUsePackage() throws Exception {
        var owner = model._class("example.Root");
        var root = new Schema(null, node("{}"), null);
        var child = new Schema(null, node("{}"), root);
        assertSame(owner.getPackage(), factory.objectContainer(owner, null));
        assertSame(owner.getPackage(), factory.objectContainer(owner, root));
        assertSame(owner.getPackage(), factory.objectContainer(owner, child));
    }

    @Test void lexicalAncestorsIgnoreKeywordNamesAndDecodePointerTokens() throws Exception {
        var content = node("""
          {"properties":{"a/b":{"properties":{"items":{"properties":{"detail":{}}}}}}}
          """);
        var root = new Schema(null, content, null);
        var store = factory.getSchemaStore();
        String delimiters = factory.getGenerationConfig().getRefFragmentPathDelimiters();
        var child = store.create(root, "#/properties/a~1b/properties/items/properties/detail", delimiters);
        var ancestors = factory.lexicalAncestors(child);
        assertEquals(2, ancestors.size());
        assertEquals(List.of("items", "a/b"), ancestors.stream().map(NestedClassesRuleFactory.LexicalAncestor::schema).map(factory::ancestorName).toList());
        assertTrue(factory.lexicalAncestors(root).isEmpty());
        assertTrue(factory.lexicalAncestors(null).isEmpty());
        assertTrue(factory.lexicalAncestors(new Schema(URI.create("#definitions/x"), node("{}"), root)).isEmpty());
        var rootType = model._class("example.Root");
        var lexical = rootType._class(JMod.PUBLIC | JMod.STATIC, "Items");
        root.setJavaType(rootType);
        assertFalse(ancestors.get(0).isStructural());
        ancestors.get(0).schema().setJavaType(lexical);
        assertSame(lexical, factory.objectContainer(rootType, child));
    }

    @Test void nestedObjectRuleCreatesStaticClassAndResolvesCollisions() throws Exception {
        var owner = model._class("example.Root");
        var content = node("{\"type\":\"object\",\"additionalProperties\":false}");
        var root = new Schema(null, content, null);
        root.setJavaType(owner);
        var a = new Schema(null, content, root);
        var b = new Schema(null, content, root);
        var rule = factory.getTypeRule();
        var first = (JDefinedClass) rule.apply("Root", content, null, owner, a);
        var second = (JDefinedClass) rule.apply("Root", content, null, owner, b);
        assertEquals("Root__1", first.name());
        assertEquals("Root__2", second.name());
        assertSame(owner, first.outer());
        assertTrue((first.mods().getValue() & JMod.STATIC) != 0);
        assertSame(first, a.getJavaType());
    }

    @Test void schemaRuleReturnsCachedTypeWithoutCreatingAnotherClass() throws Exception {
        var content = node("{\"type\":\"object\"}");
        var schema = new Schema(null, content, null);
        var existing = model._class("example.Existing");
        schema.setJavaType(existing);
        assertSame(existing, factory.getSchemaRule().apply("Ignored", content, null,
                model._package("example"), schema));
    }

    @ParameterizedTest
    @CsvSource({"string,java.lang.String","integer,java.lang.Integer","boolean,java.lang.Boolean","number,java.lang.Double","null,java.lang.Object"})
    void scalarRuleMatchesUpstream(String type, String expected) throws Exception {
        var content = node("{\"type\":\"" + type + "\"}");
        var schema = new Schema(null, content, null);
        assertEquals(expected, factory.getTypeRule().apply("Scalar", content, null,
                model._package("example"), schema).fullName());
    }

    @Test void emptyArrayIsListOfObjectAndUniqueArrayIsSet() throws Exception {
        var rule = new NestedArrayRule(factory);
        var pack = model._package("example");
        for (boolean unique : List.of(false, true)) {
            var content = node("{\"type\":\"array\",\"uniqueItems\":" + unique + "}");
            var schema = new Schema(null, content, null);
            JClass result = rule.apply("Values", content, null, pack, schema);
            assertEquals(unique ? "java.util.Set" : "java.util.List", result.erasure().fullName());
            assertEquals("java.lang.Object", result.getTypeParameters().get(0).fullName());
            assertSame(result, schema.getJavaType());
        }
    }

    @Test void enumRuleAvoidsAllEnclosingNames() throws Exception {
        var outer = model._class("example.Root");
        var inner = outer._class(JMod.PUBLIC | JMod.STATIC, "Inner");
        var rule = new NestedEnumRule(factory);
        var content = node("{\"enum\":[\"a\"]}");
        assertNotEquals("Root", rule.getEnumName("Root", content, inner));
        assertNotEquals("Inner", rule.getEnumName("Inner", content, inner));
        assertEquals("Other", rule.getEnumName("Other", content, inner));
    }

    @Test void binaryNamesCompareAcrossDifferentPathsAndCase() throws Exception {
        var outer = model._class("example.Root");
        var branch = outer._class(JMod.PUBLIC | JMod.STATIC, "Address");
        branch._class(JMod.PUBLIC | JMod.STATIC, "Detail");
        assertTrue(BinaryNames.taken(outer, "address$detail"));
        assertTrue(BinaryNames.taken(model._package("example"), "ROOT$ADDRESS$DETAIL"));
        assertFalse(BinaryNames.taken(model._package("unrelated"), "Root$Address$Detail"));
        assertFalse(BinaryNames.taken(outer, "Address$Other"));
        assertTrue(BinaryNames.taken(branch, "Root"));
        model._class("example.Root$Address$NewType");
        assertTrue(BinaryNames.taken(branch, "newtype"));
    }

    @Test void builderBaseNameIsReserved() throws Exception {
        var config = new org.jsonschema2pojo.DefaultGenerationConfig() {
            @Override public boolean isGenerateBuilders() { return true; }
            @Override public boolean isUseInnerClassBuilders() { return true; }
        };
        var pack = model._package("example");
        model._class("example.Order$OrderBuilderBase");
        assertTrue(BinaryNames.objectTaken(pack, "Order", config, new org.jsonschema2pojo.util.NameHelper(config)));
        assertFalse(BinaryNames.objectTaken(pack, "Other", config, new org.jsonschema2pojo.util.NameHelper(config)));
    }

    @Test void lexicalAncestorParserDistinguishesStructuralSteps() throws Exception {
        var content = node("""
          {"properties":{"arr":{"items":{"extends":{"properties":{"detail":{}}}}}}}
          """);
        var root = new Schema(null, content, null);
        var child = factory.getSchemaStore().create(root, "#/properties/arr/items/extends/properties/detail",
                factory.getGenerationConfig().getRefFragmentPathDelimiters());
        var ancestors = factory.lexicalAncestors(child);
        assertEquals(List.of("extends", "items", "properties"),
                ancestors.stream().map(NestedClassesRuleFactory.LexicalAncestor::keyword).toList());
        assertTrue(ancestors.get(0).isStructural());
        assertTrue(ancestors.get(1).isStructural());
        assertFalse(ancestors.get(2).isStructural());
        assertTrue(factory.lexicalAncestors(new Schema(URI.create("#/properties"), node("{}"), root)).isEmpty());
        assertTrue(factory.lexicalAncestors(new Schema(URI.create("#/unknown"), node("{}"), root)).isEmpty());
    }

    @Test void nestedArrayReusesAlreadyGeneratedItemsAndPreservesExistingType() throws Exception {
        var content = node("{\"type\":\"array\",\"items\":{\"type\":\"string\"}}");
        var schema = new Schema(null, content, null);
        var item = factory.getSchemaStore().create(schema, "#/items",
                factory.getGenerationConfig().getRefFragmentPathDelimiters());
        item.setJavaType(model.ref(String.class));
        var existing = model.ref(java.util.List.class).narrow(model.ref(Integer.class));
        schema.setJavaType(existing);
        JClass result = new NestedArrayRule(factory).apply("Values", content, null,
                model._package("example"), schema);
        assertEquals("java.lang.String", result.getTypeParameters().get(0).fullName());
        assertSame(existing, schema.getJavaType());
    }

    @Test void legacyPathUsesReferringClassOnlyWithinSameDocument() throws Exception {
        var root = new Schema(URI.create("file:/Root.json"), node("{}"), null);
        var rootType = model._class("example.Root");
        var own = rootType._class(JMod.PUBLIC | JMod.STATIC, "Own");
        var other = model._class("example.Other");
        var legacy = new Schema(URI.create("file:/Root.json#definitions.detail"), node("{}"), root);
        root.setJavaType(rootType);
        assertSame(own, factory.objectContainer(own, legacy));
        assertSame(rootType, factory.objectContainer(other, legacy));
        assertSame(rootType, factory.objectContainer(other.getPackage(), legacy));
    }
}
