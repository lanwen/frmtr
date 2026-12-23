package dev.lanwen.frmtr.gradle.rewrite;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

/** Checks lambda targets and overloads against javac's attribution of both versions of the file. */
final class LambdaAttribution implements AutoCloseable {

    private final JavaCompiler compiler;

    private final StandardJavaFileManager fileManager;

    private final List<String> options;
    private final Map<Path, String> explicitPeers;

    LambdaAttribution(List<Path> classpath, List<Path> sourceDirectories, Map<Path, String> explicitPeers, Integer release)
            throws IOException {
        this.explicitPeers = explicitPeers;
        compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalArgumentException("lambda attribution requires a JDK");
        }
        options = release == null
            ? List.of("-proc:none", "-Xprefer:source")
            : List.of("-proc:none", "-Xprefer:source", "--release", release.toString());
        fileManager = compiler.getStandardFileManager(null, Locale.ROOT, null);
        try {
            fileManager.setLocationFromPaths(StandardLocation.CLASS_PATH, classpath);
            fileManager.setLocationFromPaths(StandardLocation.SOURCE_PATH, sourceDirectories);
        } catch (RuntimeException | IOException ex) {
            fileManager.close();
            throw ex;
        }
    }

    Result inspect(Path file, String source) throws IOException {
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        List<JavaFileObject> inputs = new ArrayList<>();
        inputs.add(sourceFile(file, source));
        explicitPeers.forEach((path, snapshot) -> {
            if (!file.equals(path)) {
                inputs.add(sourceFile(path, snapshot));
            }
        });
        var task = (JavacTask) compiler.getTask(null, fileManager, diagnostics, options, null, inputs);
        var unit = task.parse().iterator().next();
        var trees = Trees.instance(task);
        var paths = new SourcePaths(trees, unit);
        paths.scan(unit, null);
        task.analyze();
        diagnostics.getDiagnostics()
                .stream()
                .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                .findFirst()
                .ifPresent(diagnostic -> {
                    throw new IllegalArgumentException(diagnostic.getMessage(Locale.ROOT));
                });

        Elements elements = task.getElements();
        Types types = task.getTypes();
        Map<Integer, Lambda> lambdas = new LinkedHashMap<>();
        for (LambdaPath lambda : paths.lambdas) {
            TypeMirror target = trees.getTypeMirror(lambda.path());
            lambdas.put(
                lambda.start(),
                new Lambda(
                    stableType(target),
                    returnsVoid(target, types, elements),
                    lambda.bodyStart(),
                    lambda.bodyEnd()
                )
            );
        }
        List<Call> calls = new ArrayList<>();
        for (TreePath path : paths.calls) {
            if (
                !(trees.getElement(path) instanceof ExecutableElement method)
                || !(method.getEnclosingElement() instanceof TypeElement owner)
            ) {
                throw new IllegalArgumentException("a method or constructor could not be resolved");
            }
            String signature = path.getLeaf() instanceof MethodInvocationTree call
                ? stableType(trees.getTypeMirror(new TreePath(path, call.getMethodSelect())))
                : stableType(method.asType());
            calls.add(new Call(
                elements.getBinaryName(owner).toString(),
                method.getSimpleName().toString(),
                stableType(method.asType()),
                signature,
                stableType(trees.getTypeMirror(path))
            ));
        }
        return new Result(lambdas, calls);
    }

    private static JavaFileObject sourceFile(Path path, String source) {
        return new SimpleJavaFileObject(path.toUri(), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
    }

    private static boolean returnsVoid(TypeMirror target, Types types, Elements elements) {
        List<? extends TypeMirror> bounds = target instanceof IntersectionType intersection
            ? intersection.getBounds()
            : List.of(target);
        var objectMethods = ElementFilter.methodsIn(elements.getTypeElement("java.lang.Object").getEnclosedElements())
                .stream()
                .filter(method -> method.getModifiers().contains(Modifier.PUBLIC)
                        && !method.getModifiers().contains(Modifier.STATIC)
                )
                .toList();
        List<Boolean> returnKinds = new ArrayList<>();
        for (TypeMirror bound : bounds) {
            if (!(bound instanceof DeclaredType declared) || !(declared.asElement() instanceof TypeElement type)) {
                throw new IllegalArgumentException("the functional interface could not be resolved");
            }
            for (ExecutableElement method : ElementFilter.methodsIn(elements.getAllMembers(type))) {
                if (method.getModifiers().contains(Modifier.ABSTRACT)) {
                    var signature = (ExecutableType) types.asMemberOf(declared, method);
                    if (!redeclaresObjectMethod(method, signature, objectMethods, types)) {
                        returnKinds.add(signature.getReturnType().getKind() == TypeKind.VOID);
                    }
                }
            }
        }
        if (returnKinds.isEmpty() || returnKinds.stream().distinct().count() != 1) {
            throw new IllegalArgumentException("the functional interface return type could not be resolved");
        }
        return returnKinds.getFirst();
    }

    private static boolean redeclaresObjectMethod(
            ExecutableElement method,
            ExecutableType signature,
            List<ExecutableElement> objectMethods,
            Types types
    ) {
        return objectMethods.stream()
                .anyMatch(objectMethod -> method.getSimpleName().equals(objectMethod.getSimpleName())
                        && types.isSubsignature(signature, (ExecutableType) objectMethod.asType())
                );
    }

    private static String stableType(TypeMirror type) {
        if (type == null || type.getKind() == TypeKind.ERROR) {
            throw new IllegalArgumentException("an expression type could not be resolved");
        }
        return type.toString().replaceAll("capture#\\d+", "capture");
    }

    @Override
    public void close() throws IOException {
        fileManager.close();
    }

    record Result(Map<Integer, Lambda> lambdas, List<Call> calls) {
        List<String> targets() {
            return lambdas.values()
                    .stream()
                    .map(Lambda::target)
                    .toList();
        }
    }

    record Lambda(String target, boolean returnsVoid, int bodyStart, int bodyEnd) {}

    record Call(String owner, String name, String declaration, String signature, String resultType) {}

    private record LambdaPath(TreePath path, int start, int bodyStart, int bodyEnd) {}

    private static final class SourcePaths extends TreePathScanner<Void, Void> {

        private final Trees trees;

        private final CompilationUnitTree unit;

        private final List<LambdaPath> lambdas = new ArrayList<>();

        private final List<TreePath> calls = new ArrayList<>();

        private SourcePaths(Trees trees, CompilationUnitTree unit) {
            this.trees = trees;
            this.unit = unit;
        }

        @Override
        public Void visitLambdaExpression(LambdaExpressionTree lambda, Void unused) {
            var positions = trees.getSourcePositions();
            lambdas.add(new LambdaPath(
                getCurrentPath(),
                (int) positions.getStartPosition(unit, lambda),
                (int) positions.getStartPosition(unit, lambda.getBody()),
                (int) positions.getEndPosition(unit, lambda.getBody())
            ));
            return super.visitLambdaExpression(lambda, unused);
        }

        @Override
        public Void visitMethodInvocation(MethodInvocationTree call, Void unused) {
            calls.add(getCurrentPath());
            return super.visitMethodInvocation(call, unused);
        }

        @Override
        public Void visitNewClass(NewClassTree call, Void unused) {
            calls.add(getCurrentPath());
            return super.visitNewClass(call, unused);
        }

        @Override
        public Void visitMemberReference(MemberReferenceTree call, Void unused) {
            calls.add(getCurrentPath());
            return super.visitMemberReference(call, unused);
        }
    }
}
