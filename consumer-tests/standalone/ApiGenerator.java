package example.consumer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.jsonschema2pojo.SchemaGenerator;
import org.jsonschema2pojo.SchemaMapper;

import com.sun.codemodel.JCodeModel;

import io.github.wigbam.jsonschema2pojo.nested.NestedClassesRuleFactory;

/** Plain Java 8 so it also runs with jsonschema2pojo 1.2.x on a Java 8 JVM. */
public final class ApiGenerator {
    public static final class CustomFactory extends NestedClassesRuleFactory {
        @Override
        public org.jsonschema2pojo.rules.Rule<com.sun.codemodel.JDocCommentable, com.sun.codemodel.JDocComment> getDescriptionRule() {
            org.jsonschema2pojo.rules.Rule<com.sun.codemodel.JDocCommentable, com.sun.codemodel.JDocComment> delegate = super.getDescriptionRule();
            return (name, node, parent, target, schema) -> {
                com.sun.codemodel.JDocComment comment = delegate.apply(name, node, parent, target, schema);
                comment.append(" Custom consumer marker.");
                return comment;
            };
        }
    }

    public static void main(String[] args) throws Exception {
        Path input = Paths.get(args[0]);
        Path output = Files.createDirectories(Paths.get(args[1]));
        JCodeModel model = new JCodeModel();
        SchemaMapper mapper = new SchemaMapper(new CustomFactory(), new SchemaGenerator());
        mapper.generate(model, "Order", "example.generated", input.toUri().toURL());
        model.build(output.toFile());
    }
}
