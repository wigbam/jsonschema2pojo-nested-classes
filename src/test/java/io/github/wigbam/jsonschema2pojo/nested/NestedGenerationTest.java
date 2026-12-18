package io.github.wigbam.jsonschema2pojo.nested;

import com.sun.codemodel.JCodeModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsonschema2pojo.DefaultGenerationConfig;
import org.jsonschema2pojo.Jackson2Annotator;
import org.jsonschema2pojo.SchemaGenerator;
import org.jsonschema2pojo.SchemaMapper;
import org.jsonschema2pojo.SchemaStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.tools.ToolProvider;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class NestedGenerationTest {
    @TempDir Path temp;
    private SchemaMapper mapper() {
        var config = new DefaultGenerationConfig() {
            @Override public boolean isIncludeGeneratedAnnotation() { return false; }
        };
        return new SchemaMapper(new NestedClassesRuleFactory(config, new Jackson2Annotator(config),
                new SchemaStore()), new SchemaGenerator());
    }

    private void generate(SchemaMapper mapper, JCodeModel model, String name, String json) throws Exception {
        Path input = temp.resolve(name + ".json");
        Files.writeString(input, json);
        mapper.generate(model, name, "example", input.toUri().toURL());
    }

    private URLClassLoader compile(JCodeModel model) throws Exception {
        Path src = Files.createDirectories(temp.resolve("src"));
        Path classes = Files.createDirectories(temp.resolve("classes"));
        model.build(src.toFile());
        List<String> args = new ArrayList<>(List.of("-classpath", System.getProperty("java.class.path"), "-d", classes.toString()));
        try (var files = Files.walk(src)) {
            files.filter(p -> p.toString().endsWith(".java")).sorted().map(Path::toString).forEach(args::add);
        }
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler);
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)), "Generated sources must compile");
        return new URLClassLoader(new URL[]{classes.toUri().toURL()}, getClass().getClassLoader());
    }

    private Class<?> nested(Class<?> owner, String name) throws Exception {
        Class<?> type = Class.forName(owner.getName() + "$" + name, true, owner.getClassLoader());
        assertSame(owner, type.getDeclaringClass());
        assertTrue(Modifier.isStatic(type.getModifiers()));
        assertTrue(Modifier.isPublic(type.getModifiers()));
        assertNotNull(type.getConstructor().newInstance());
        return type;
    }

    @Test void multipleLevelsAndJacksonRoundTrip() throws Exception {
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

    @Test void distinctRootsCanReuseNestedNames() throws Exception {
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

    @Test void inlineArrayItemsRetainEnclosingClass() throws Exception {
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

    @Test void repeatedReferenceAndSelfReference() throws Exception {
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

    @Test void externalSchemaStaysTopLevel() throws Exception {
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

    @Test void enclosingNameCollision() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
          {"type":"object","properties":{"root":{"type":"object","properties":{"name":{"type":"string"}}}}}
          """);
        try (var loader = compile(model)) { nested(loader.loadClass("example.Root"), "Root__1"); }
    }

    @Test void explicitJavaTypeStaysTopLevel() throws Exception {
        var model = new JCodeModel();
        generate(mapper(), model, "Root", """
          {"type":"object","properties":{"detail":{"type":"object","javaType":"example.Explicit",
          "properties":{"name":{"type":"string"}}}}}
          """);
        try (var loader = compile(model)) {
            assertEquals(loader.loadClass("example.Explicit"), loader.loadClass("example.Root").getMethod("getDetail").getReturnType());
        }
    }
}
