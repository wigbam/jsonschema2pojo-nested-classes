package io.github.wigbam.jsonschema2pojo.nested;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.tools.ToolProvider;

import org.jsonschema2pojo.DefaultGenerationConfig;
import org.jsonschema2pojo.Jackson2Annotator;
import org.jsonschema2pojo.SchemaGenerator;
import org.jsonschema2pojo.SchemaMapper;
import org.jsonschema2pojo.SchemaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.codemodel.JCodeModel;

class NestedGenerationTest {
    @TempDir
    Path temp;

    private SchemaMapper mapper() {
        return mapper(new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return false;
            }
        });
    }

    private SchemaMapper mapper(DefaultGenerationConfig config) {
        return new SchemaMapper(new NestedClassesRuleFactory(config, new Jackson2Annotator(config), new SchemaStore()), new SchemaGenerator());
    }

    private void generate(SchemaMapper mapper, JCodeModel model, String name, String json) throws Exception {
        Path input = temp.resolve(name + ".json");
        Files.writeString(input, json);
        mapper.generate(model, name, "example", input.toUri().toURL());
    }

    private URLClassLoader compile(JCodeModel model) throws Exception {
        Path src = Files.createDirectories(temp.resolve("src"));
        Path classes = Files.createDirectories(temp.resolve("classes"));
        model.build(src.toFile(), (java.io.PrintStream) null);
        List<String> args = new ArrayList<>(List.of("-classpath", System.getProperty("java.class.path"), "-d", classes.toString()));
        try (var files = Files.walk(src)) {
            files.filter(p -> p.toString().endsWith(".java")).sorted().map(Path::toString).forEach(args::add);
        }
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler);
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)), "Generated sources must compile");
        return new URLClassLoader(new URL[] { classes.toUri().toURL() }, getClass().getClassLoader());
    }

    private Class<?> nested(Class<?> owner, String name) throws Exception {
        Class<?> type = Class.forName(owner.getName() + "$" + name, true, owner.getClassLoader());
        assertSame(owner, type.getDeclaringClass());
        assertTrue(Modifier.isStatic(type.getModifiers()));
        assertTrue(Modifier.isPublic(type.getModifiers()));
        assertNotNull(type.getConstructor().newInstance());
        return type;
    }

    @Test
    void multipleLevelsAndJacksonRoundTrip() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Customer", """
                {"type":"object","properties":{"address":{"type":"object","properties":{
                "coordinates":{"type":"object","properties":{"latitude":{"type":"number"}}}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> customer = loader.loadClass("example.Customer");
            Class<?> address = nested(customer, "Address");
            Class<?> coordinates = nested(address, "Coordinates");
            assertEquals(address, customer.getMethod("getAddress").getReturnType());
            assertEquals(coordinates, address.getMethod("getCoordinates").getReturnType());
            assertThrows(ClassNotFoundException.class, () -> loader.loadClass("example.Address"));
            var jackson = new ObjectMapper();
            Object value = jackson.readValue("{\"address\":{\"coordinates\":{\"latitude\":1.5}}}", customer);
            assertEquals(1.5, jackson.readTree(jackson.writeValueAsString(value)).path("address").path("coordinates").path("latitude").asDouble());
        }
    }

    @Test
    void distinctRootsCanReuseNestedNames() throws Exception {
        var model = new JCodeModel();
        var mapper = mapper();
        generate(mapper, model, "First", """
                {"type":"object","properties":{"detail":{"type":"object","properties":{"name":{"type":"string"}}}}}
                """);
        generate(mapper, model, "Second", """
                {"type":"object","properties":{"detail":{"type":"object","properties":{"count":{"type":"integer"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> a = nested(loader.loadClass("example.First"), "Detail");
            Class<?> b = nested(loader.loadClass("example.Second"), "Detail");
            assertNotEquals(a, b);
            assertEquals(String.class, a.getMethod("getName").getReturnType());
            assertEquals(Integer.class, b.getMethod("getCount").getReturnType());
        }
    }

    @Test
    void inlineArrayItemsRetainEnclosingClass() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Order", """
                {"type":"object","properties":{"details":{"type":"object","properties":{
                "items":{"type":"array","items":{"type":"object","properties":{"code":{"type":"string"}}}}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> detail = nested(loader.loadClass("example.Order"), "Details");
            Class<?> item = nested(detail, "Item");
            var list = (ParameterizedType) detail.getMethod("getItems").getGenericReturnType();
            assertEquals(item, list.getActualTypeArguments()[0]);
        }
    }

    @Test
    void repeatedReferenceAndSelfReference() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Tree", """
                {"type":"object","definitions":{"branch":{"type":"object","properties":{"parent":{"$ref":"#"}}}},
                "properties":{"left":{"$ref":"#/definitions/branch"},"right":{"$ref":"#/definitions/branch"}}}
                """);
        try (var loader = compile(model)) {
            Class<?> tree = loader.loadClass("example.Tree");
            Class<?> branch = nested(tree, "Branch");
            assertEquals(branch, tree.getMethod("getLeft").getReturnType());
            assertEquals(branch, tree.getMethod("getRight").getReturnType());
            assertEquals(tree, branch.getMethod("getParent").getReturnType());
        }
    }

    @Test
    void externalSchemaStaysTopLevel() throws Exception {
        var model = new JCodeModel();
        Files.writeString(temp.resolve("External.json"), """
                {"type":"object","properties":{"detail":{"type":"object","properties":{"name":{"type":"string"}}}}}
                """);
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{"external":{"$ref":"External.json"}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> external = loader.loadClass("example.External");
            assertEquals(external, root.getMethod("getExternal").getReturnType());
            nested(external, "Detail");
        }
    }

    @Test
    void enclosingNameCollision() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{"root":{"type":"object","properties":{"name":{"type":"string"}}}}}
                """);
        try (var loader = compile(model)) {
            nested(loader.loadClass("example.Root"), "Root__1");
        }
    }

    @Test
    void explicitJavaTypeStaysTopLevel() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{"detail":{"type":"object","javaType":"example.Explicit",
                "properties":{"name":{"type":"string"}}}}}
                """);
        try (var loader = compile(model)) {
            assertEquals(loader.loadClass("example.Explicit"), loader.loadClass("example.Root").getMethod("getDetail").getReturnType());
        }
    }

    private void copyOriginalFixtures() throws Exception {
        for (String name : List.of("singleLevel", "multipleLevel", "externalRef", "arrayItemWithDefinition")) {
            try (var stream = getClass().getResourceAsStream("/pr1380/" + name + ".json")) {
                assertNotNull(stream);
                Files.copy(stream, temp.resolve(name + ".json"));
            }
        }
    }

    private void originalGenerate(SchemaMapper mapper, JCodeModel model, String name) throws Exception {
        mapper.generate(model, Character.toUpperCase(name.charAt(0)) + name.substring(1), "example", temp.resolve(name + ".json").toUri().toURL());
    }

    private void assertSingleLevel(URLClassLoader loader) throws Exception {
        Class<?> root = loader.loadClass("example.SingleLevel");
        assertEquals(Boolean.class, nested(root, "NestedOne").getMethod("getBar").getReturnType());
        assertEquals(Integer.class, nested(root, "NestedTwo").getMethod("getFoo").getReturnType());
    }

    private void assertMultipleLevel(URLClassLoader loader) throws Exception {
        Class<?> root = loader.loadClass("example.MultipleLevel");
        assertEquals(String.class, nested(root, "NestedOne").getMethod("getFoo").getReturnType());
        Class<?> two = nested(root, "NestedTwo");
        assertEquals(nested(two, "Bar"), two.getMethod("getBar").getReturnType());
    }

    private void assertOriginalArray(URLClassLoader loader) throws Exception {
        Class<?> root = loader.loadClass("example.ArrayItemWithDefinition");
        Class<?> parent = nested(root, "Parent");
        Class<?> child = nested(parent, "Child");
        assertEquals(loader.loadClass("example.SingleLevel"), child.getMethod("getExternal").getReturnType());
        assertEquals(parent, ((ParameterizedType) root.getMethod("getRefarray").getGenericReturnType()).getActualTypeArguments()[0]);
    }

    @Test
    void originalSingleLevel() throws Exception {
        copyOriginalFixtures();
        var model = new JCodeModel();
        originalGenerate(mapper(), model, "singleLevel");
        try (var loader = compile(model)) {
            assertSingleLevel(loader);
        }
    }

    @Test
    void originalMultipleLevel() throws Exception {
        copyOriginalFixtures();
        var model = new JCodeModel();
        originalGenerate(mapper(), model, "multipleLevel");
        try (var loader = compile(model)) {
            assertMultipleLevel(loader);
        }
    }

    @Test
    void originalExternalRef() throws Exception {
        copyOriginalFixtures();
        var model = new JCodeModel();
        originalGenerate(mapper(), model, "externalRef");
        try (var loader = compile(model)) {
            assertSingleLevel(loader);
            assertEquals(loader.loadClass("example.SingleLevel"), loader.loadClass("example.ExternalRef").getMethod("getSubschema").getReturnType());
        }
    }

    @Test
    void originalArrayWithDefinition() throws Exception {
        copyOriginalFixtures();
        var model = new JCodeModel();
        originalGenerate(mapper(), model, "arrayItemWithDefinition");
        try (var loader = compile(model)) {
            assertSingleLevel(loader);
            assertOriginalArray(loader);
        }
    }

    @Test
    void originalAllSchemasTogether() throws Exception {
        copyOriginalFixtures();
        var model = new JCodeModel();
        var mapper = mapper();
        for (String name : List.of("arrayItemWithDefinition", "externalRef", "multipleLevel", "singleLevel")) {
            originalGenerate(mapper, model, name);
        }
        try (var loader = compile(model)) {
            assertSingleLevel(loader);
            assertMultipleLevel(loader);
            assertOriginalArray(loader);
            assertEquals(loader.loadClass("example.SingleLevel"), loader.loadClass("example.ExternalRef").getMethod("getSubschema").getReturnType());
        }
    }

    @Test
    void foreignDefinitionBeforeRoot() throws Exception {
        var model = new JCodeModel();
        Files.writeString(temp.resolve("Foreign.json"), """
                {"type":"object","definitions":{"detail":{"type":"object","properties":{"label":{"type":"string"}}}},
                 "properties":{"own":{"$ref":"#/definitions/detail"}}}
                """);
        var mapper = mapper();
        generate(mapper, model, "Caller", """
                {"type":"object","properties":{"foreign":{"$ref":"Foreign.json#/definitions/detail"}}}
                """);
        mapper.generate(model, "Foreign", "example", temp.resolve("Foreign.json").toUri().toURL());
        try (var loader = compile(model)) {
            Class<?> foreign = loader.loadClass("example.Foreign");
            Class<?> detail = nested(foreign, "Detail");
            assertEquals(detail, foreign.getMethod("getOwn").getReturnType());
            assertEquals(detail, loader.loadClass("example.Caller").getMethod("getForeign").getReturnType());
            assertThrows(ClassNotFoundException.class, () -> loader.loadClass("example.Caller$Detail"));
            assertThrows(ClassNotFoundException.class, () -> loader.loadClass("example.Detail"));
        }
    }

    @Test
    void definitionsOnlyDocumentUsesPackageScope() throws Exception {
        var model = new JCodeModel();
        Files.writeString(temp.resolve("Definitions.json"), """
                {"definitions":{"detail":{"type":"object","properties":{"label":{"type":"string"}}}}}
                """);
        generate(mapper(), model, "Caller", """
                {"type":"object","properties":{"foreign":{"$ref":"Definitions.json#/definitions/detail"}}}
                """);
        try (var loader = compile(model)) {
            assertEquals(loader.loadClass("example.Detail"), loader.loadClass("example.Caller").getMethod("getForeign").getReturnType());
            assertThrows(ClassNotFoundException.class, () -> loader.loadClass("example.Definitions"));
        }
    }

    @Test
    void rootArrayItemsAreTopLevel() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Things", """
                {"type":"array","items":{"type":"object","properties":{"code":{"type":"string"}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> thing = loader.loadClass("example.Thing");
            assertNull(thing.getDeclaringClass());
            assertEquals(String.class, thing.getMethod("getCode").getReturnType());
        }
    }

    @Test
    void sameRootInlinePropertyReferenceReusesType() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{"alias":{"$ref":"#/properties/detail"},
                "detail":{"type":"object","properties":{"value":{"type":"string"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> detail = nested(root, "Detail");
            assertEquals(detail, root.getMethod("getAlias").getReturnType());
            assertEquals(detail, root.getMethod("getDetail").getReturnType());
        }
    }

    @Test
    void nestedDefinitionOwnedByDocumentNotFirstReferrer() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","definitions":{"shared":{"type":"object","properties":{"value":{"type":"string"}}}},
                 "properties":{"left":{"type":"object","properties":{"ref":{"$ref":"#/definitions/shared"}}},
                               "right":{"$ref":"#/definitions/shared"}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> shared = nested(root, "Shared");
            assertEquals(shared, nested(root, "Left").getMethod("getRef").getReturnType());
            assertEquals(shared, root.getMethod("getRight").getReturnType());
        }
    }

    @Test
    void deepForwardReferenceUsesLexicalOwner() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{
                 "alias":{"$ref":"#/properties/owner/properties/detail"},
                 "owner":{"type":"object","properties":{"detail":{"type":"object","properties":{"value":{"type":"string"}}}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> detail = nested(nested(root, "Owner"), "Detail");
            assertEquals(detail, root.getMethod("getAlias").getReturnType());
        }
    }

    @Test
    void rootArrayItemOwnsItsNestedObjects() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Things", """
                {"type":"array","items":{"type":"object","properties":{"detail":{"type":"object","properties":{"value":{"type":"string"}}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> thing = loader.loadClass("example.Thing");
            assertEquals(nested(thing, "Detail"), thing.getMethod("getDetail").getReturnType());
        }
    }

    @Test
    void explicitJavaTypeOwnsItsNestedObjects() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{"explicit":{"type":"object","javaType":"other.Explicit",
                 "properties":{"detail":{"type":"object","properties":{"value":{"type":"string"}}}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> explicit = loader.loadClass("other.Explicit");
            assertEquals(nested(explicit, "Detail"), explicit.getMethod("getDetail").getReturnType());
        }
    }

    @Test
    void enumNameCannotShadowEnclosingClass() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{"root":{"type":"string","enum":["yes","no"]}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> type = root.getMethod("getRoot").getReturnType();
            assertTrue(type.isEnum());
            assertSame(root, type.getDeclaringClass());
            assertNotEquals("Root", type.getSimpleName());
            assertEquals(2, type.getEnumConstants().length);
        }
    }

    @Test
    void foreignRootEnumRemainsTopLevel() throws Exception {
        var model = new JCodeModel();
        Files.writeString(temp.resolve("Status.json"), """
                {"type":"string","enum":["active","inactive"]}
                """);
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{"status":{"$ref":"Status.json"}}}
                """);
        try (var loader = compile(model)) {
            Class<?> status = loader.loadClass("example.Status");
            assertTrue(status.isEnum());
            assertEquals(status, loader.loadClass("example.Root").getMethod("getStatus").getReturnType());
        }
    }

    @Test
    void mapsSetsAndNestedArrays() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{
                 "entries":{"type":"array","uniqueItems":true,"items":{"type":"object","properties":{"id":{"type":"integer"}}}},
                 "matrix":{"type":"array","items":{"type":"array","items":{"type":"integer"}}},
                 "dictionary":{"type":"object","additionalProperties":{"type":"object","properties":{"code":{"type":"string"}}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            var set = (ParameterizedType) root.getMethod("getEntries").getGenericReturnType();
            assertEquals(java.util.Set.class, set.getRawType());
            assertEquals(nested(root, "Entry"), set.getActualTypeArguments()[0]);
            var matrix = (ParameterizedType) root.getMethod("getMatrix").getGenericReturnType();
            assertEquals(List.class, matrix.getRawType());
            assertEquals(Integer.class, ((ParameterizedType) matrix.getActualTypeArguments()[0]).getActualTypeArguments()[0]);
            Class<?> dictionary = nested(root, "Dictionary");
            var map = (ParameterizedType) dictionary.getMethod("getAdditionalProperties").getGenericReturnType();
            assertEquals(java.util.Map.class, map.getRawType());
            Class<?> value = (Class<?>) map.getActualTypeArguments()[1];
            assertSame(dictionary, value.getDeclaringClass());
            assertEquals(String.class, value.getMethod("getCode").getReturnType());
        }
    }

    @Test
    void nestedConstructorsFluentBuildersAndObjectMethods() throws Exception {
        var model = new JCodeModel();
        generate(mapper(new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return false;
            }

            @Override
            public boolean isIncludeConstructors() {
                return true;
            }

            @Override
            public boolean isGenerateBuilders() {
                return true;
            }

            @Override
            public boolean isSerializable() {
                return true;
            }
        }), model, "Root", """
                {"type":"object","properties":{"detail":{"type":"object","additionalProperties":false,
                "properties":{"value":{"type":"string"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> detail = nested(loader.loadClass("example.Root"), "Detail");
            Object a = detail.getConstructor(String.class).newInstance("one");
            Object b = detail.getConstructor(String.class).newInstance("one");
            assertEquals(a, b);
            assertEquals(a.hashCode(), b.hashCode());
            assertTrue(a.toString().contains("one"));
            assertTrue(java.io.Serializable.class.isAssignableFrom(detail));
            assertSame(a, detail.getMethod("withValue", String.class).invoke(a, "two"));
            assertEquals("two", detail.getMethod("getValue").invoke(a));
        }
    }

    @Test
    void nestedInnerClassBuilder() throws Exception {
        var model = new JCodeModel();
        generate(mapper(new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return false;
            }

            @Override
            public boolean isGenerateBuilders() {
                return true;
            }

            @Override
            public boolean isUseInnerClassBuilders() {
                return true;
            }
        }), model, "Root", """
                {"type":"object","properties":{"detail":{"type":"object","properties":{"value":{"type":"string"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> detail = nested(loader.loadClass("example.Root"), "Detail");
            Object builder = detail.getMethod("builder").invoke(null);
            Object result = builder.getClass().getMethod("build").invoke(builder);
            assertEquals(detail, result.getClass());
        }
    }

    @Test
    void namingConfigurationAndPrimitiveTypes() throws Exception {
        var model = new JCodeModel();
        generate(mapper(new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return false;
            }

            @Override
            public boolean isUsePrimitives() {
                return true;
            }

            @Override
            public boolean isUseTitleAsClassname() {
                return true;
            }

            @Override
            public String getClassNamePrefix() {
                return "X";
            }

            @Override
            public String getClassNameSuffix() {
                return "Dto";
            }
        }), model, "Root", """
                {"type":"object","properties":{"detail":{"type":["object","null"],"title":"Named",
                  "properties":{"count":{"type":"integer"},"active":{"type":"boolean"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> detail = nested(loader.loadClass("example.XRootDto"), "XNamedDto");
            assertEquals(int.class, detail.getMethod("getCount").getReturnType());
            assertEquals(boolean.class, detail.getMethod("isActive").getReturnType());
        }
    }

    @Test
    void nestedInheritanceFromSharedDefinition() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","definitions":{"base":{"type":"object","properties":{"id":{"type":"string"}}}},
                 "properties":{"child":{"type":"object","extends":{"$ref":"#/definitions/base"},
                                        "properties":{"value":{"type":"integer"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> base = nested(root, "Base");
            Class<?> child = nested(root, "Child");
            assertEquals(base, child.getSuperclass());
            assertEquals(String.class, child.getMethod("getId").getReturnType());
            assertEquals(Integer.class, child.getMethod("getValue").getReturnType());
        }
    }

    @Test
    void explicitExistingJavaTypeIsReused() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{"detail":{"type":"object","existingJavaType":"java.util.Map<java.lang.String,java.lang.String>"}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            assertEquals(java.util.Map.class, root.getMethod("getDetail").getReturnType());
            assertThrows(ClassNotFoundException.class, () -> loader.loadClass("example.Root$Detail"));
        }
    }

    @Test
    void independentGenerationSessionsDoNotShareClasses() throws Exception {
        String json = """
                {"type":"object","properties":{"detail":{"type":"object","properties":{"value":{"type":"string"}}}}}
                """;
        var first = new JCodeModel();
        var second = new JCodeModel();
        generate(mapper(), first, "Root", json);
        generate(mapper(), second, "Root", json);
        var a = Files.createDirectories(temp.resolve("first"));
        var b = Files.createDirectories(temp.resolve("second"));
        first.build(a.toFile(), (java.io.PrintStream) null);
        second.build(b.toFile(), (java.io.PrintStream) null);
        assertEquals(Files.readString(a.resolve("example/Root.java")), Files.readString(b.resolve("example/Root.java")));
    }

    @Test
    void schemaKeywordsUsedAsPropertyNamesDoNotChangeOwnership() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{"properties":{"type":"object","properties":{
                 "items":{"type":"object","additionalProperties":false,"properties":{"additionalProperties":{"type":"object","properties":{
                 "value":{"type":"string"}}}}}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> properties = nested(loader.loadClass("example.Root"), "Properties");
            Class<?> items = nested(properties, "Items");
            Class<?> additionalProperties = nested(items, "AdditionalProperties");
            assertEquals(String.class, additionalProperties.getMethod("getValue").getReturnType());
        }
    }

    @Test
    void gsonRoundTripUsesNestedTypes() throws Exception {
        var config = new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return false;
            }

            @Override
            public org.jsonschema2pojo.AnnotationStyle getAnnotationStyle() {
                return org.jsonschema2pojo.AnnotationStyle.GSON;
            }
        };
        var mapper = new SchemaMapper(new NestedClassesRuleFactory(config, new org.jsonschema2pojo.GsonAnnotator(config), new SchemaStore()), new SchemaGenerator());
        var model = new JCodeModel();
        generate(mapper, model, "Root", """
                {"type":"object","additionalProperties":false,"properties":{"detail":{"type":"object",
                "additionalProperties":false,"properties":{"value":{"type":"string"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> detail = nested(root, "Detail");
            var gson = new com.google.gson.Gson();
            Object value = gson.fromJson("{\"detail\":{\"value\":\"hello\"}}", root);
            Object nestedValue = root.getMethod("getDetail").invoke(value);
            assertEquals(detail, nestedValue.getClass());
            assertEquals("hello", detail.getMethod("getValue").invoke(nestedValue));
            assertEquals(com.google.gson.JsonParser.parseString("{\"detail\":{\"value\":\"hello\"}}"), com.google.gson.JsonParser.parseString(gson.toJson(value)));
        }
    }

    @Test
    void mutuallyRecursiveExternalObjects() throws Exception {
        Files.writeString(temp.resolve("Beta.json"), """
                {"type":"object","properties":{"alpha":{"$ref":"Alpha.json"},
                "detail":{"type":"object","properties":{"code":{"type":"string"}}}}}
                """);
        var model = new JCodeModel();
        generate(mapper(), model, "Alpha", """
                {"type":"object","properties":{"beta":{"$ref":"Beta.json"},
                "detail":{"type":"object","properties":{"count":{"type":"integer"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> alpha = loader.loadClass("example.Alpha");
            Class<?> beta = loader.loadClass("example.Beta");
            assertEquals(beta, alpha.getMethod("getBeta").getReturnType());
            assertEquals(alpha, beta.getMethod("getAlpha").getReturnType());
            assertNotEquals(nested(alpha, "Detail"), nested(beta, "Detail"));
        }
    }

    @Test
    void mutuallyRecursiveDefinitions() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","definitions":{
                  "first":{"type":"object","properties":{"next":{"$ref":"#/definitions/second"}}},
                  "second":{"type":"object","properties":{"previous":{"$ref":"#/definitions/first"}}}},
                "properties":{"start":{"$ref":"#/definitions/first"}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> first = nested(root, "First");
            Class<?> second = nested(root, "Second");
            assertEquals(second, first.getMethod("getNext").getReturnType());
            assertEquals(first, second.getMethod("getPrevious").getReturnType());
        }
    }

    @Test
    void forwardReferenceThroughArrayItems() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{
                  "alias":{"$ref":"#/properties/entries/items/properties/detail"},
                  "entries":{"type":"array","items":{"type":"object","properties":{
                    "detail":{"type":"object","properties":{"value":{"type":"string"}}}}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> entry = nested(root, "Entry");
            Class<?> detail = nested(entry, "Detail");
            assertEquals(detail, root.getMethod("getAlias").getReturnType());
        }
    }

    @Test
    void parallelIndependentFactoriesProduceIdenticalOutput() throws Exception {
        Path input = temp.resolve("Root.json");
        Files.writeString(input, """
                {"type":"object","properties":{"detail":{"type":"object","properties":{"value":{"type":"string"}}}}}
                """);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            var tasks = new ArrayList<java.util.concurrent.Callable<String>>();
            for (int i = 0; i < 8; i++) {
                Path output = Files.createDirectories(temp.resolve("parallel-" + i));
                tasks.add(() -> {
                    var model = new JCodeModel();
                    mapper().generate(model, "Root", "example", input.toUri().toURL());
                    model.build(output.toFile(), (java.io.PrintStream) null);
                    return Files.readString(output.resolve("example/Root.java"));
                });
            }
            var results = pool.invokeAll(tasks, 30, java.util.concurrent.TimeUnit.SECONDS);
            String expected = results.get(0).get();
            for (var result : results)
                assertEquals(expected, result.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void nestedPrimitiveBinaryAndExcludedFieldsPreserveObjectMethods() throws Exception {
        var config = new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return false;
            }

            @Override
            public boolean isUsePrimitives() {
                return true;
            }

            @Override
            public String[] getToStringExcludes() {
                return new String[] { "secret" };
            }
        };
        var model = new JCodeModel();
        generate(mapper(config), model, "Root", """
                {"type":"object","properties":{"detail":{"type":"object","title":"Detail documentation",
                "description":"Nested documentation","$comment":"Comment","javaInterfaces":["java.io.Serializable"],
                "additionalProperties":false,"excludedFromEqualsAndHashCode":["secret"],
                "properties":{
                  "longValue":{"type":"integer","existingJavaType":"long"},
                  "floatValue":{"type":"number","existingJavaType":"float"},
                  "doubleValue":{"type":"number"},
                  "flag":{"type":"boolean"},
                  "count":{"type":"integer"},
                  "byteValue":{"type":"integer","existingJavaType":"byte"},
                  "binary":{"type":"string","media":{"binaryEncoding":"base64"}},
                  "secret":{"type":"string"},
                  "ignored":{"type":"string","excludedFromEqualsAndHashCode":true}
                }}}}
                """);
        try (var loader = compile(model)) {
            Class<?> detail = nested(loader.loadClass("example.Root"), "Detail");
            assertTrue(java.io.Serializable.class.isAssignableFrom(detail));
            var jackson = new ObjectMapper();
            Object first = jackson.readValue("{\"longValue\":5,\"floatValue\":1.5,\"doubleValue\":2.5,\"flag\":true,\"count\":3,\"byteValue\":7,\"binary\":\"AQI=\",\"secret\":\"one\",\"ignored\":\"one\"}", detail);
            Object second = jackson.readValue("{\"longValue\":5,\"floatValue\":1.5,\"doubleValue\":2.5,\"flag\":true,\"count\":3,\"byteValue\":7,\"binary\":\"AQI=\",\"secret\":\"two\",\"ignored\":\"two\"}", detail);
            assertEquals(first, second);
            assertEquals(first.hashCode(), second.hashCode());
            assertArrayEquals(new byte[] { 1, 2 }, (byte[]) detail.getMethod("getBinary").invoke(first));
            assertFalse(first.toString().contains("secret="));
            assertTrue(first.toString().contains("binary={1,2}"));
        }
    }

    @Test
    void finalJavaSuperclassIsReusedWithoutNestedClass() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{"detail":{"type":"object","extendsJavaClass":"java.lang.String"}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            assertEquals(String.class, root.getMethod("getDetail").getReturnType());
            assertThrows(ClassNotFoundException.class, () -> loader.loadClass("example.Root$Detail"));
        }
    }

    @Test
    void inlineInheritanceUsesSeparateSiblingBase() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{"child":{"type":"object",
                "extends":{"type":"object","properties":{"id":{"type":"string"}}},
                "properties":{"count":{"type":"integer"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> child = nested(root, "Child");
            assertEquals(nested(root, "ChildParent"), child.getSuperclass());
            assertEquals(String.class, child.getMethod("getId").getReturnType());
            assertEquals(Integer.class, child.getMethod("getCount").getReturnType());
        }
    }

    @Test
    void annotationAndDisabledObjectMethods() throws Exception {
        var model = new JCodeModel();
        generate(mapper(new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return true;
            }

            @Override
            public String getTargetVersion() {
                return "17";
            }

            @Override
            public boolean isIncludeHashcodeAndEquals() {
                return false;
            }

            @Override
            public boolean isIncludeToString() {
                return false;
            }
        }), model, "Root", """
                {"type":"object","properties":{"detail":{"type":"object","properties":{"label":{"type":"string"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> detail = nested(loader.loadClass("example.Root"), "Detail");
            assertEquals(Object.class, detail.getMethod("toString").getDeclaringClass());
            assertEquals(Object.class, detail.getMethod("equals", Object.class).getDeclaringClass());
            assertTrue(Files.readString(temp.resolve("src/example/Root.java")).contains("@Generated"));
        }
    }

    @Test
    void namesDifferingOnlyByCaseGetDistinctNestedClasses() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{
                "theURL":{"type":"object","properties":{"a":{"type":"string"}}},
                "theUrl":{"type":"object","properties":{"b":{"type":"string"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> upper = root.getMethod("getTheURL").getReturnType();
            Class<?> mixed = root.getMethod("getTheUrl").getReturnType();
            assertNotEquals(upper, mixed, "properties from different schemas must not share a class");
            assertNotEquals(upper.getSimpleName().toLowerCase(), mixed.getSimpleName().toLowerCase(), "nested class files must not clash on case-insensitive file systems");
            assertSame(upper, nested(root, upper.getSimpleName()));
            assertSame(mixed, nested(root, mixed.getSimpleName()));
            assertEquals(String.class, upper.getMethod("getA").getReturnType());
            assertEquals(String.class, mixed.getMethod("getB").getReturnType());
        }
    }

    @Test
    void enumNameDifferingOnlyByCaseFromNestedClassIsRenamed() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{
                "theURL":{"type":"object","properties":{"a":{"type":"string"}}},
                "theUrl":{"type":"string","enum":["x","y"]}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> type = root.getMethod("getTheURL").getReturnType();
            Class<?> enumType = root.getMethod("getTheUrl").getReturnType();
            assertTrue(enumType.isEnum());
            assertSame(root, enumType.getDeclaringClass());
            assertNotEquals(type.getSimpleName().toLowerCase(), enumType.getSimpleName().toLowerCase());
        }
    }

    /**
     * NestedObjectRule copies the upstream ObjectRule body (toString, equals,
     * hashCode, constructors, builders...). Generating the same object schema both
     * ways and comparing the class bodies detects drift when the upstream baseline
     * changes.
     */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = { false, true })
    void nestedClassBodyMatchesUpstreamTopLevelClass(boolean innerBuilder) throws Exception {
        var config = new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return false;
            }

            @Override
            public boolean isIncludeConstructors() {
                return true;
            }

            @Override
            public boolean isIncludeAllPropertiesConstructor() {
                return true;
            }

            @Override
            public boolean isGenerateBuilders() {
                return true;
            }

            @Override
            public boolean isUseInnerClassBuilders() {
                return innerBuilder;
            }

            @Override
            public boolean isSerializable() {
                return true;
            }

            @Override
            public boolean isIncludeJsr303Annotations() {
                return true;
            }

            @Override
            public boolean isIncludeDynamicAccessors() {
                return true;
            }
        };
        String address = """
                {"type":"object","description":"Postal address","required":["city"],
                "excludedFromEqualsAndHashCode":["note"],
                "properties":{"city":{"type":"string"},"zip":{"type":"integer"},"lat":{"type":"number"},
                "active":{"type":"boolean"},"note":{"type":"string"},
                "tags":{"type":"array","uniqueItems":true,"items":{"type":"string"}}}}
                """;
        assertClassBodyParity(config, address);
    }

    private void assertClassBodyParity(DefaultGenerationConfig config, String address) throws Exception {
        var upstreamModel = new JCodeModel();
        var upstream = new SchemaMapper(new org.jsonschema2pojo.rules.RuleFactory(config, new Jackson2Annotator(config), new SchemaStore()), new SchemaGenerator());
        Path upstreamInput = temp.resolve("Address.json");
        Files.writeString(upstreamInput, address);
        upstream.generate(upstreamModel, "Address", "example", upstreamInput.toUri().toURL());

        var nestedModel = new JCodeModel();
        generate(mapper(config), nestedModel, "Root", "{\"type\":\"object\",\"properties\":{\"address\":" + address + "}}");

        Path up = Files.createDirectories(temp.resolve("parity-upstream"));
        Path ne = Files.createDirectories(temp.resolve("parity-nested"));
        upstreamModel.build(up.toFile(), (java.io.PrintStream) null);
        nestedModel.build(ne.toFile(), (java.io.PrintStream) null);

        List<String> expected = classBody(Files.readString(up.resolve("example/Address.java")), "public class Address");
        List<String> actual = classBody(Files.readString(ne.resolve("example/Root.java")), "public static class Address").stream().map(l -> l.replace("Root.Address", "Address")).toList();
        actual = new ArrayList<>(actual);
        actual.set(0, actual.get(0).replace("public static class", "public class"));
        assertEquals(expected, actual);
    }

    /**
     * Trimmed, non-blank lines from the class declaration line to its closing
     * brace.
     */
    private static List<String> classBody(String source, String declaration) {
        List<String> lines = source.lines().toList();
        int start = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).trim().startsWith(declaration)) {
                start = i;
                break;
            }
        }
        assertTrue(start >= 0, "declaration not found: " + declaration);
        List<String> body = new ArrayList<>();
        int depth = 0;
        boolean opened = false;
        for (int i = start; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            // serialVersionUID is derived from the class name, so it legitimately differs.
            if (line.startsWith("private final static long serialVersionUID"))
                line = "serialVersionUID";
            if (!line.isEmpty())
                body.add(line);
            for (char c : line.toCharArray()) {
                if (c == '{') {
                    depth++;
                    opened = true;
                }
                if (c == '}')
                    depth--;
            }
            if (opened && depth == 0)
                break;
        }
        return body;
    }

    @Test
    void inheritedClassBodyMatchesUpstream() throws Exception {
        var config = new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return false;
            }

            @Override
            public boolean isIncludeConstructors() {
                return true;
            }

            @Override
            public boolean isGenerateBuilders() {
                return true;
            }
        };
        // A shared explicit Java type makes inheritance identical in both layouts.
        Files.writeString(temp.resolve("Base.json"), """
                {"type":"object","javaType":"example.Base","properties":{"id":{"type":"string"}}}
                """);
        assertClassBodyParity(config, """
                {"type":"object","extends":{"$ref":"Base.json"},
                 "properties":{"city":{"type":"string"},"zip":{"type":"integer"}}}
                """);
    }

    @Test
    void forwardReferenceThroughKeywordNamedOwners() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{
                  "first":{"$ref":"#/properties/items/properties/detail"},
                  "second":{"$ref":"#/properties/extends/properties/detail"},
                  "items":{"type":"object","properties":{"detail":{"type":"object","properties":{"a":{"type":"string"}}}}},
                  "extends":{"type":"object","properties":{"detail":{"type":"object","properties":{"b":{"type":"integer"}}}}}
                }}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> first = root.getMethod("getFirst").getReturnType();
            Class<?> second = root.getMethod("getSecond").getReturnType();
            assertSame(root.getMethod("getItems").getReturnType(), first.getDeclaringClass());
            assertSame(root.getMethod("getExtends").getReturnType(), second.getDeclaringClass());
            assertEquals(String.class, first.getMethod("getA").getReturnType());
            assertEquals(Integer.class, second.getMethod("getB").getReturnType());
            assertNotEquals(first, second);
        }
    }

    @Test
    void foreignRootArrayOwnsReferencedItemDescendants() throws Exception {
        Files.writeString(temp.resolve("Things.json"), """
                {"type":"array","items":{"type":"object","properties":{
                  "detail":{"type":"object","properties":{"value":{"type":"string"}}}}}}
                """);
        var model = new JCodeModel();
        var mapper = mapper();
        generate(mapper, model, "Caller", """
                {"type":"object","properties":{"foreign":{"$ref":"Things.json#/items/properties/detail"}}}
                """);
        mapper.generate(model, "Things", "example", temp.resolve("Things.json").toUri().toURL());
        try (var loader = compile(model)) {
            Class<?> thing = loader.loadClass("example.Thing");
            Class<?> detail = nested(thing, "Detail");
            assertEquals(detail, loader.loadClass("example.Caller").getMethod("getForeign").getReturnType());
            assertEquals(detail, thing.getMethod("getDetail").getReturnType());
        }
    }

    @Test
    void enumFirstAndCaseOnlyEnumCollisionsRemainDistinct() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{
                  "theURL":{"type":"string","enum":["a"]},
                  "theUrl":{"type":"object","properties":{"value":{"type":"integer"}}},
                  "myID":{"type":"string","enum":["one"]},
                  "myId":{"type":"string","enum":["two"]}}}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> first = root.getMethod("getTheURL").getReturnType();
            Class<?> second = root.getMethod("getTheUrl").getReturnType();
            Class<?> third = root.getMethod("getMyID").getReturnType();
            Class<?> fourth = root.getMethod("getMyId").getReturnType();
            assertTrue(first.isEnum());
            assertEquals(Integer.class, second.getMethod("getValue").getReturnType());
            assertTrue(third.isEnum());
            assertTrue(fourth.isEnum());
            assertNotEquals(third, fourth);
            assertNotEquals(third.getSimpleName().toLowerCase(java.util.Locale.ROOT), fourth.getSimpleName().toLowerCase(java.util.Locale.ROOT));
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = { false, true })
    void distinctNestingPathsHaveDistinctBinaryNames(boolean nestedFirst) throws Exception {
        String flat = "\"address$Detail\":{\"type\":\"object\",\"properties\":{\"flat\":{\"type\":\"string\"}}}";
        String deep = "\"address\":{\"type\":\"object\",\"properties\":{\"detail\":{\"type\":\"object\",\"properties\":{\"deep\":{\"type\":\"integer\"}}}}}";
        var model = new JCodeModel();
        generate(mapper(), model, "Root", "{\"type\":\"object\",\"properties\":{" + (nestedFirst ? deep + "," + flat : flat + "," + deep) + "}}");
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> flatType = root.getMethod("getAddress$Detail").getReturnType();
            Class<?> owner = root.getMethod("getAddress").getReturnType();
            Class<?> deepType = owner.getMethod("getDetail").getReturnType();
            assertSame(root, flatType.getDeclaringClass());
            assertSame(owner, deepType.getDeclaringClass());
            assertFalse(flatType.getName().equalsIgnoreCase(deepType.getName()));
            assertEquals(String.class, flatType.getMethod("getFlat").getReturnType());
            assertEquals(Integer.class, deepType.getMethod("getDeep").getReturnType());
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = { false, true })
    void rootAndNestedClassCannotShareBinaryName(boolean nestedFirst) throws Exception {
        var model = new JCodeModel();
        var mapper = mapper();
        String root = """
                {"type":"object","properties":{"address":{"type":"object","properties":{"city":{"type":"string"}}}}}
                """;
        String flat = """
                {"type":"object","properties":{"other":{"type":"integer"}}}
                """;
        if (nestedFirst) {
            generate(mapper, model, "Root", root);
            generate(mapper, model, "Root$Address", flat);
        } else {
            generate(mapper, model, "Root$Address", flat);
            generate(mapper, model, "Root", root);
        }
        try (var loader = compile(model)) {
            Class<?> nested = loader.loadClass("example.Root").getMethod("getAddress").getReturnType();
            assertEquals(String.class, nested.getMethod("getCity").getReturnType());
            Class<?> top = loader.loadClass("example.Root$Address" + (nestedFirst ? "__1" : ""));
            assertNull(top.getDeclaringClass());
            assertEquals(Integer.class, top.getMethod("getOther").getReturnType());
            assertFalse(nested.getName().equalsIgnoreCase(top.getName()));
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = { false, true })
    void nestedEnumAndDollarNamedClassCannotShareBinaryName(boolean nestedFirst) throws Exception {
        String flat = "\"address$Detail\":{\"type\":\"object\",\"properties\":{\"value\":{\"type\":\"string\"}}}";
        String deep = "\"address\":{\"type\":\"object\",\"properties\":{\"detail\":{\"type\":\"string\",\"enum\":[\"one\",\"two\"]}}}";
        var model = new JCodeModel();
        generate(mapper(), model, "Root", "{\"type\":\"object\",\"properties\":{" + (nestedFirst ? deep + "," + flat : flat + "," + deep) + "}}");
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> flatType = root.getMethod("getAddress$Detail").getReturnType();
            Class<?> enumType = root.getMethod("getAddress").getReturnType().getMethod("getDetail").getReturnType();
            assertTrue(enumType.isEnum());
            assertFalse(flatType.getName().equalsIgnoreCase(enumType.getName()));
        }
    }

    @Test
    void explicitBinaryConflictIsRejectedRatherThanRenamed() throws Exception {
        var model = new JCodeModel();
        var mapper = mapper();
        generate(mapper, model, "Root", """
                {"type":"object","properties":{"address":{"type":"object"}}}
                """);
        var ex = assertThrows(IllegalStateException.class, () -> generate(mapper, model, "Explicit", """
                {"type":"object","javaType":"example.Root$Address"}
                """));
        assertTrue(ex.getMessage().contains("Conflicting generated binary class name"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = { false, true })
    void builderBinaryNamesAreReserved(boolean nestedFirst) throws Exception {
        var config = new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return false;
            }

            @Override
            public boolean isGenerateBuilders() {
                return true;
            }

            @Override
            public boolean isUseInnerClassBuilders() {
                return true;
            }
        };
        String flat = "\"address$AddressBuilder\":{\"type\":\"object\"}";
        String deep = "\"address\":{\"type\":\"object\",\"properties\":{\"city\":{\"type\":\"string\"}}}";
        var model = new JCodeModel();
        generate(mapper(config), model, "Root", "{\"type\":\"object\",\"properties\":{" + (nestedFirst ? deep + "," + flat : flat + "," + deep) + "}}");
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            Class<?> flatType = root.getMethod("getAddress$AddressBuilder").getReturnType();
            Class<?> address = root.getMethod("getAddress").getReturnType();
            Object builder = address.getMethod("builder").invoke(null);
            assertFalse(builder.getClass().getName().equalsIgnoreCase(flatType.getName()));
            assertEquals(address, builder.getClass().getMethod("build").invoke(builder).getClass());
        }
    }

    @Test
    void typeShapesAndExplicitArrayType() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
                {"type":"object","properties":{
                  "implicit":{"properties":{"value":{"type":"integer"}}},
                  "empty":{"type":[]},
                  "union":{"type":["string","integer"]},
                  "nonStringType":{"type":true},
                  "detail":{"type":"object","properties":{
                    "objects":{"type":"array","existingJavaType":"java.util.ArrayList"},
                    "excludedFalse":{"type":"string","excludedFromEqualsAndHashCode":false},
                    "formatted":{"type":"array","format":"unknown","items":{"type":"string"}}
                  }}
                }}
                """);
        try (var loader = compile(model)) {
            Class<?> root = loader.loadClass("example.Root");
            assertEquals(Integer.class, root.getMethod("getImplicit").getReturnType().getMethod("getValue").getReturnType());
            Class<?> detail = root.getMethod("getDetail").getReturnType();
            assertEquals(java.util.ArrayList.class, detail.getMethod("getObjects").getReturnType());
            Object a = detail.getConstructor().newInstance();
            Object b = detail.getConstructor().newInstance();
            detail.getMethod("setObjects", java.util.ArrayList.class).invoke(a, new java.util.ArrayList<>(List.of("one")));
            detail.getMethod("setObjects", java.util.ArrayList.class).invoke(b, new java.util.ArrayList<>(List.of("one")));
            assertEquals(a, b);
            assertEquals(a.hashCode(), b.hashCode());
            assertTrue(a.toString().contains("one"));
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = { false, true })
    void nestedParcelableSourceIncludesCreatorAndConstructors(boolean constructors) throws Exception {
        var config = new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return false;
            }

            @Override
            public boolean isParcelable() {
                return true;
            }

            @Override
            public boolean isIncludeConstructors() {
                return constructors;
            }
        };
        var model = new JCodeModel();
        generate(mapper(config), model, "Root", """
                {"type":"object","properties":{"detail":{"type":"object","properties":{"value":{"type":"string"}}}}}
                """);
        var src = Files.createDirectories(temp.resolve("parcelable"));
        model.build(src.toFile(), (java.io.PrintStream) null);
        String code = Files.readString(src.resolve("example/Root.java"));
        assertTrue(code.contains("public static class Detail"));
        assertTrue(code.contains("Detail()"));
        var members = model._getClass("example.Root").classes();
        com.sun.codemodel.JDefinedClass detail = null;
        while (members.hasNext()) {
            var member = members.next();
            if (member.name().equals("Detail"))
                detail = member;
        }
        assertNotNull(detail);
        assertTrue(detail.fields().containsKey("CREATOR"));
        boolean parcelConstructor = false;
        var ctors = detail.constructors();
        while (ctors.hasNext()) {
            var ctor = ctors.next();
            if (ctor.params().size() == 1 && ctor.params().get(0).type().fullName().equals("android.os.Parcel")) {
                parcelConstructor = true;
            }
        }
        assertTrue(parcelConstructor, "Nested type must have a Parcel constructor");
        assertTrue(code.contains("writeToParcel"));
        // Android runtime is deliberately not required for this source-level test.
    }

    @Test
    void customStaticFieldIsExcludedFromGeneratedObjectMethods() throws Exception {
        var config = new DefaultGenerationConfig() {
            @Override
            public boolean isIncludeGeneratedAnnotation() {
                return false;
            }
        };
        var factory = new NestedClassesRuleFactory(config, new Jackson2Annotator(config), new SchemaStore()) {
            @Override
            public org.jsonschema2pojo.rules.Rule<com.sun.codemodel.JDefinedClass, com.sun.codemodel.JDefinedClass> getPropertiesRule() {
                var delegate = super.getPropertiesRule();
                return (name, node, parent, target, schema) -> {
                    var generated = delegate.apply(name, node, parent, target, schema);
                    if (target.outer() != null) {
                        generated.field(com.sun.codemodel.JMod.PUBLIC | com.sun.codemodel.JMod.STATIC, String.class, "staticMarker", com.sun.codemodel.JExpr.lit("marker"));
                    }
                    return generated;
                };
            }
        };
        var model = new JCodeModel();
        generate(new SchemaMapper(factory, new SchemaGenerator()), model, "Root", """
                {"type":"object","properties":{"detail":{"type":"object","properties":{"value":{"type":"string"}}}}}
                """);
        try (var loader = compile(model)) {
            Class<?> type = nested(loader.loadClass("example.Root"), "Detail");
            Object a = type.getConstructor().newInstance();
            Object b = type.getConstructor().newInstance();
            assertEquals(a, b);
            int hash = a.hashCode();
            type.getField("staticMarker").set(null, "changed");
            assertEquals(hash, a.hashCode());
            assertEquals(a, b);
            assertFalse(a.toString().contains("staticMarker"));
        }
    }
}
