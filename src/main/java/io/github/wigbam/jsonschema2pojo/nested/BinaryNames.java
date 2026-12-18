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

import com.sun.codemodel.JClass;
import com.sun.codemodel.JClassContainer;
import com.sun.codemodel.JDefinedClass;
import com.sun.codemodel.JPackage;
import java.util.Iterator;
import org.jsonschema2pojo.GenerationConfig;
import org.jsonschema2pojo.util.NameHelper;

/** Package-local binary class-file naming, independent of source nesting paths. */
final class BinaryNames {
    private BinaryNames() { }

    static String binaryName(JClass type) {
        JClass outer = type.outer();
        return outer == null ? type.name() : binaryName(outer) + "$" + type.name();
    }

    private static String candidate(JClassContainer container, String name) {
        return container instanceof JDefinedClass owner ? binaryName(owner) + "$" + name : name;
    }

    // Only descend into branches which could contain the requested binary name.
    // Case-independent comparison also protects case-insensitive file systems.
    private static boolean contains(Iterator<JDefinedClass> classes, String prefix,
                                    String wanted, JDefinedClass except) {
        while (classes.hasNext()) {
            JDefinedClass type = classes.next();
            String binary = prefix + type.name();
            if (type != except && binary.equalsIgnoreCase(wanted)) return true;
            String childPrefix = binary + "$";
            if (wanted.regionMatches(true, 0, childPrefix, 0, childPrefix.length())
                    && contains(type.classes(), childPrefix, wanted, except)) return true;
        }
        return false;
    }

    static boolean taken(JClassContainer container, String name) {
        // Java also prohibits member types from shadowing an enclosing type.
        for (JClass owner = container instanceof JDefinedClass c ? c : null;
             owner != null; owner = owner.outer()) {
            if (owner.name().equalsIgnoreCase(name)) return true;
        }
        return contains(container.getPackage().classes(), "", candidate(container, name), null);
    }

    static boolean objectTaken(JClassContainer container, String name, GenerationConfig config,
                               NameHelper names) {
        if (taken(container, name)) return true;
        if (!config.isGenerateBuilders() || !config.isUseInnerClassBuilders()) return false;
        // The upstream default inner builders are emitted before the properties.
        String builder = candidate(container, name) + "$" + name + names.getBuilderClassNameSuffix();
        JPackage pkg = container.getPackage();
        return contains(pkg.classes(), "", builder, null)
                || contains(pkg.classes(), "", builder + names.getBaseBuilderClassNameSuffix(), null);
    }

    /** Explicit javaType names are not renamed. Reject a binary-only conflict. */
    static void validate(JDefinedClass type) {
        String binary = binaryName(type);
        if (contains(type.getPackage().classes(), "", binary, type)) {
            throw new IllegalStateException("Conflicting generated binary class name "
                    + type.getPackage().name() + "." + binary + " for explicit javaType");
        }
        type.classes().forEachRemaining(BinaryNames::validate);
    }
}
