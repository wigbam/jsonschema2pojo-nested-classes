package example.consumer;
import com.sun.codemodel.JCodeModel;
import org.jsonschema2pojo.SchemaMapper;
import org.jsonschema2pojo.SchemaGenerator;
import io.github.wigbam.jsonschema2pojo.nested.NestedClassesRuleFactory;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ApiGenerator {
    public static final class CustomFactory extends NestedClassesRuleFactory {
        @Override public org.jsonschema2pojo.rules.Rule<com.sun.codemodel.JDocCommentable, com.sun.codemodel.JDocComment> getDescriptionRule() {
            var delegate = super.getDescriptionRule();
            return (name, node, parent, target, schema) -> {
                var comment = delegate.apply(name, node, parent, target, schema);
                comment.append(" Custom consumer marker.");
                return comment;
            };
        }
    }

    public static void main(String[] args) throws Exception {
        Path input = Path.of(args[0]);
        Path output = Files.createDirectories(Path.of(args[1]));
        var model = new JCodeModel();
        var mapper = new SchemaMapper(new CustomFactory(), new SchemaGenerator());
        mapper.generate(model, "Order", "example.generated", input.toUri().toURL());
        model.build(output.toFile());
    }
}
