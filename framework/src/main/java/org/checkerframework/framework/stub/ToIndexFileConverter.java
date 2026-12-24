package org.checkerframework.framework.stub;

import com.github.javaparser.ParseException;
import com.github.javaparser.ParseProblemException;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.PackageDeclaration;
import com.github.javaparser.ast.StubUnit;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.InitializerDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.ReceiverParameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import com.github.javaparser.ast.nodeTypes.NodeWithTypeParameters;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.type.ArrayType;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.PrimitiveType;
import com.github.javaparser.ast.type.ReferenceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.TypeParameter;
import com.github.javaparser.ast.type.VoidType;
import com.github.javaparser.ast.type.WildcardType;
import com.github.javaparser.ast.visitor.GenericVisitorAdapter;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.DataInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.checkerframework.afu.scenelib.Annotation;
import org.checkerframework.afu.scenelib.el.AClass;
import org.checkerframework.afu.scenelib.el.ADeclaration;
import org.checkerframework.afu.scenelib.el.AElement;
import org.checkerframework.afu.scenelib.el.AField;
import org.checkerframework.afu.scenelib.el.AMethod;
import org.checkerframework.afu.scenelib.el.AScene;
import org.checkerframework.afu.scenelib.el.ATypeElement;
import org.checkerframework.afu.scenelib.el.AnnotationDef;
import org.checkerframework.afu.scenelib.el.BoundLocation;
import org.checkerframework.afu.scenelib.el.DefException;
import org.checkerframework.afu.scenelib.el.LocalLocation;
import org.checkerframework.afu.scenelib.el.TypePathEntry;
import org.checkerframework.afu.scenelib.io.IndexFileParser;
import org.checkerframework.afu.scenelib.io.IndexFileWriter;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.signature.qual.BinaryName;
import org.checkerframework.checker.signature.qual.ClassGetName;
import org.checkerframework.checker.signature.qual.DotSeparatedIdentifiers;
import org.checkerframework.checker.signature.qual.FullyQualifiedName;
import org.checkerframework.checker.signature.qual.Identifier;
import org.checkerframework.framework.util.StaticJavaParserUtil;
import org.checkerframework.javacutil.BugInCF;

/**
 * Converts a JAIF file plus a stub file into index files (JAIFs). Note that the resulting index
 * files will not include annotation definitions, for which stubfiles do not generally provide
 * complete information.
 *
 * <p>An instance of the class represents conversion of 1 stub file, but the static {@link
 * #main(String[])} method converts multiple stub files, instantiating the class multiple times.
 */
public class ToIndexFileConverter extends GenericVisitorAdapter<Void, AElement> {

  // The asm library is not on this class's compile classpath, so the following three constants
  // are written literally rather than as references to fields of org.objectweb.asm.TypePath.

  /**
   * The {@code step} value of a {@link TypePathEntry} that steps from an array type to its
   * component type; that is, {@code org.objectweb.asm.TypePath.ARRAY_ELEMENT}.
   */
  private static final int ARRAY_ELEMENT = 0;

  /**
   * The {@code step} value of a {@link TypePathEntry} that steps from a wildcard to its bound; that
   * is, {@code org.objectweb.asm.TypePath.WILDCARD_BOUND}.
   */
  private static final int WILDCARD_BOUND = 2;

  /**
   * The {@code step} value of a {@link TypePathEntry} that steps from a parameterized type to one
   * of its type arguments; that is, {@code org.objectweb.asm.TypePath.TYPE_ARGUMENT}.
   */
  private static final int TYPE_ARGUMENT = 3;

  /**
   * The package and imports that determine the meaning of a type name written in a detached node,
   * which is not part of any compilation unit, such as a node that a test creates.
   */
  private final ImportContext detachedImportContext;

  /**
   * The package and the imports of a compilation unit, which determine the meaning of a simple or
   * partially qualified type name written in the compilation unit.
   *
   * @param pkgName a package name, such as {@code java.util}, or null for the unnamed package
   * @param singleTypeImports the types that single-type imports import, such as {@code
   *     java.util.List} for {@code import java.util.List;}
   * @param onDemandImports the packages and types that imports-on-demand import from, such as
   *     {@code java.util} for {@code import java.util.*;}
   */
  private record ImportContext(
      @Nullable @DotSeparatedIdentifiers String pkgName,
      List<@FullyQualifiedName String> singleTypeImports,
      List<@FullyQualifiedName String> onDemandImports) {

    /**
     * Creates the import context of the compilation unit that has the given package declaration and
     * import declarations.
     *
     * @param pkgDecl a compilation unit's package declaration, or null if there is none
     * @param importDecls the compilation unit's import declarations, or null if there are none
     * @return the import context
     */
    @SuppressWarnings("signature") // https://tinyurl.com/cfissue/658 for getNameAsString
    static ImportContext of(
        @Nullable PackageDeclaration pkgDecl, @Nullable List<ImportDeclaration> importDecls) {
      String pkgName = pkgDecl == null ? null : pkgDecl.getNameAsString();
      if (importDecls == null) {
        return new ImportContext(pkgName, Collections.emptyList(), Collections.emptyList());
      }
      ArrayList<@FullyQualifiedName String> singles = new ArrayList<>(importDecls.size());
      ArrayList<@FullyQualifiedName String> onDemands = new ArrayList<>(importDecls.size());
      for (ImportDeclaration decl : importDecls) {
        // This converter does not resolve a type that a static import imports, and a stub file does
        // not use a module import.
        if (!decl.isStatic() && !decl.isModule()) {
          (decl.isAsterisk() ? onDemands : singles).add(decl.getNameAsString());
        }
      }
      singles.trimToSize();
      onDemands.trimToSize();
      return new ImportContext(
          pkgName, Collections.unmodifiableList(singles), Collections.unmodifiableList(onDemands));
    }

    /**
     * Creates the import context of the given compilation unit.
     *
     * @param cu a compilation unit
     * @return the import context of {@code cu}
     */
    static ImportContext of(CompilationUnit cu) {
      return of(cu.getPackageDeclaration().orElse(null), cu.getImports());
    }
  }

  /**
   * A cache of the import contexts of the stub file's compilation units. It is an identity map
   * because a JavaParser node's {@code equals} and {@code hashCode} compare its whole subtree,
   * which is expensive.
   */
  private final IdentityHashMap<CompilationUnit, ImportContext> importContexts =
      new IdentityHashMap<>();

  /**
   * A scene that is read from the input JAIF file and that will be written to the output JAIF file.
   */
  private final AScene scene;

  /**
   * Maps a package name, such as {@code java.util}, to the compilation units of the stub file that
   * declare that package. A stub file has one compilation unit per {@code package} declaration, so
   * different compilation units can declare types in different packages. A list has more than one
   * element only when the stub file contains multiple {@code package} declarations.
   *
   * <p>It omits the compilation units in the unnamed package, because no other package can refer to
   * a type in the unnamed package. It is empty for a converter that the {@linkplain
   * #ToIndexFileConverter(PackageDeclaration, List, AScene) public constructor} creates, which
   * knows only the compilation unit in which each name is written.
   */
  private final Map<@DotSeparatedIdentifiers String, List<CompilationUnit>>
      compilationUnitsByPackage = new HashMap<>();

  /**
   * A cache for {@link #getTargets}. Maps the binary name of an annotation interface to the element
   * types in its {@code @Target} meta-annotation, or to null if they cannot be determined.
   */
  private final Map<@BinaryName String, @Nullable List<ElementType>> getTargetsCache =
      new HashMap<>();

  /**
   * A cache for {@link #resolve}. Maps a compilation unit of the stub file, and a class name as
   * written in it together with whether {@link #resolve} may guess, to the binary name that the
   * class name identifies, or to null if resolution fails, together with the type declarations that
   * the resolution searched for inherited member types. The compilation unit is part of the key
   * because its package and the types that it declares affect the result. It is an identity map
   * because a JavaParser node's {@code equals} and {@code hashCode} compare its whole subtree,
   * which is expensive.
   */
  private final IdentityHashMap<
          CompilationUnit, Map<ResolveKey, Cached<@Nullable @BinaryName String>>>
      resolveCache = new IdentityHashMap<>();

  /**
   * A key of a map in {@link #resolveCache}: the arguments of {@link #resolve} other than the
   * compilation unit.
   *
   * @param className a class name as written in the stub file
   * @param guess whether {@link #resolve} may guess a binary name
   */
  private record ResolveKey(@FullyQualifiedName String className, boolean guess) {}

  /**
   * A cache for {@link #memberTypeDeclaration}. Maps a type declaration of the stub file to a map
   * from the simple name of each of its member types to that member type's declaration. It is an
   * identity map because a JavaParser node's {@code equals} and {@code hashCode} compare its whole
   * subtree, which is expensive.
   */
  private final IdentityHashMap<TypeDeclaration<?>, Map<@Identifier String, TypeDeclaration<?>>>
      memberTypeDeclarationCache = new IdentityHashMap<>();

  /**
   * A cache for {@link #topLevelType}. Maps a compilation unit of the stub file to a map from the
   * simple name of each of its top-level types to that type's declaration. It is an identity map
   * because a JavaParser node's {@code equals} and {@code hashCode} compare its whole subtree,
   * which is expensive.
   */
  private final IdentityHashMap<CompilationUnit, Map<@Identifier String, TypeDeclaration<?>>>
      topLevelTypeCache = new IdentityHashMap<>();

  /**
   * A cache for {@link #classpathClass}. Maps a type declaration of the stub file to the class on
   * the classpath that has the same binary name and that is declared as the type declaration is, or
   * to null if there is none. It is an identity map because a JavaParser node's {@code equals} and
   * {@code hashCode} compare its whole subtree, which is expensive.
   */
  private final IdentityHashMap<TypeDeclaration<?>, @Nullable Class<?>> classpathClassCache =
      new IdentityHashMap<>();

  /**
   * The type declarations of the stub file for which {@link #classpathClass} found a class with the
   * same binary name that cannot be loaded or read, such as because its version is too new for this
   * JVM, its superclass is not on the classpath, or it is its own superclass or superinterface, or
   * whose declaring class cannot be. Such a type declaration has no usable classpath counterpart,
   * but the class might declare member types that the stub file omits, so its member types cannot
   * be determined.
   */
  private final Set<TypeDeclaration<?>> unreadableClasspathClasses =
      Collections.newSetFromMap(new IdentityHashMap<>());

  /**
   * The type declarations of the stub file whose inherited member types are being sought by {@link
   * #inheritedMemberType}. It prevents infinite recursion on a malformed stub file whose
   * inheritance is cyclic.
   */
  private final Set<TypeDeclaration<?>> inheritanceVisiting =
      Collections.newSetFromMap(new IdentityHashMap<>());

  /**
   * True if, during the current computation of a result by {@link #inheritedMemberType} or {@link
   * #resolve}, cyclic inheritance cut a search short because {@link #inheritanceVisiting} already
   * contained a type. {@link #resolve} does not cache such a result. {@link #inheritedMemberType}
   * does not store such a result in {@link #inheritedMemberTypesCache}; it stores the result in
   * {@link #inheritedMemberTypesCycleCache}, unless the call is the outermost one. Each of those
   * methods, when it computes a result that it might cache, saves the value of this field, clears
   * it, and on exit combines the saved value into it, so the value outside every such computation
   * does not matter.
   */
  private boolean inheritanceCycleCut = false;

  /**
   * The {@link Visited} graphs of the computations and the reused results that the current
   * computation of a result that {@link #inheritedMemberType} or {@link #resolve} might cache has
   * depended on so far, or null if no such computation is in progress. Together, they record the
   * type declarations of the stub file whose inherited member types {@link #inheritedMemberType}
   * has sought during the computation. Each of those methods reuses a cached result only if {@link
   * #inheritanceVisiting} contains none of the type declarations that the cached result records:
   * otherwise, cyclic inheritance would cut a fresh search short at that type declaration, and the
   * fresh search could yield a different result. Each of those methods replaces this set with an
   * empty one while it computes a result to cache, and on exit adds the computation's {@link
   * Visited} graph to the set that it replaced, if any.
   */
  private @Nullable Set<Visited> inheritanceVisited = null;

  /**
   * The type declarations of the stub file whose inherited member types {@link
   * #inheritedMemberType} sought while computing a result. Each computation, and each result that
   * it reuses, has its own node, and a node refers to the nodes of the nested computations and
   * reused results that its computation depended on. The nodes therefore form a directed acyclic
   * graph whose structure the results share, so that a result of a deep search does not store a
   * separate copy of every type declaration that the search reached. The type declarations that a
   * result records are those of the nodes reachable from its node.
   *
   * <p>A node is compared by identity.
   */
  private static final class Visited {

    /** A node that records no type declaration. */
    static final Visited EMPTY = new Visited(null, List.of());

    /**
     * The type declaration whose inherited member types this node's computation sought directly, or
     * null if there is none, as for a computation of {@link ToIndexFileConverter#resolve}.
     */
    private final @Nullable TypeDeclaration<?> declaration;

    /**
     * The nodes of the nested computations and reused results that this node's computation depended
     * on.
     */
    private final List<Visited> parts;

    /**
     * Creates a node.
     *
     * @param declaration the type declaration whose inherited member types the computation sought
     *     directly, or null if there is none
     * @param parts the nodes of the nested computations and reused results that the computation
     *     depended on
     */
    private Visited(@Nullable TypeDeclaration<?> declaration, List<Visited> parts) {
      this.declaration = declaration;
      this.parts = parts;
    }

    /**
     * Returns a node for a computation.
     *
     * @param declaration the type declaration whose inherited member types the computation sought
     *     directly, or null if there is none
     * @param parts the nodes of the nested computations and reused results that the computation
     *     depended on
     * @return a node for the computation, which may be an existing node that records the same type
     *     declarations
     */
    static Visited of(@Nullable TypeDeclaration<?> declaration, Set<Visited> parts) {
      if (declaration == null) {
        if (parts.isEmpty()) {
          return EMPTY;
        } else if (parts.size() == 1) {
          return parts.iterator().next();
        }
      }
      return new Visited(declaration, List.copyOf(parts));
    }

    /**
     * Returns true if {@code predicate} holds for every type declaration that this node records.
     *
     * @param predicate a predicate on type declarations
     * @return true if {@code predicate} holds for every type declaration that this node records
     */
    boolean allDeclarations(Predicate<TypeDeclaration<?>> predicate) {
      Set<Visited> seen = Collections.newSetFromMap(new IdentityHashMap<>());
      ArrayDeque<Visited> worklist = new ArrayDeque<>();
      worklist.add(this);
      while (!worklist.isEmpty()) {
        Visited node = worklist.remove();
        if (!seen.add(node)) {
          continue;
        }
        if (node.declaration != null && !predicate.test(node.declaration)) {
          return false;
        }
        worklist.addAll(node.parts);
      }
      return true;
    }

    /**
     * Returns the type declarations that this node records and that are in {@code set}.
     *
     * @param set a set of type declarations
     * @return the type declarations that this node records and that are in {@code set}, without
     *     duplicates
     */
    List<TypeDeclaration<?>> declarationsIn(Set<TypeDeclaration<?>> set) {
      Set<TypeDeclaration<?>> result = Collections.newSetFromMap(new IdentityHashMap<>());
      allDeclarations(d -> {
        if (set.contains(d)) {
          result.add(d);
        }
        return true;
      });
      return List.copyOf(result);
    }
  }

  /**
   * A cached result, together with the type declarations of the stub file whose inherited member
   * types {@link #inheritedMemberType} sought while computing it.
   *
   * @param <T> the type of the result
   * @param value the result
   * @param visited the type declarations whose inherited member types {@link #inheritedMemberType}
   *     sought while computing {@code value}
   */
  private record Cached<T>(T value, Visited visited) {}

  /**
   * A cache for {@link #inheritedMemberType}. Maps a type declaration of the stub file to a map
   * from the other arguments of {@link #inheritedMemberType} to its result.
   */
  private final IdentityHashMap<
          TypeDeclaration<?>, Map<InheritedMemberTypeKey, Cached<@Nullable Object>>>
      inheritedMemberTypesCache = new IdentityHashMap<>();

  /**
   * The results of the calls to {@link #inheritedMemberType}, during the current outermost call and
   * other than that outermost call, that cyclic inheritance cut short. Such a result depends on the
   * types whose search was in progress, so {@link #inheritedMemberType} does not store it in {@link
   * #inheritedMemberTypesCache}. {@link #inheritedMemberType} reuses it only if the types whose
   * search is in progress, among those that its computation visited, are the same as when it was
   * computed (see {@link #isReusable(CycleCutResult)}); then a fresh search would yield the same
   * result. Reusing it ensures that {@link #inheritedMemberType} does not search a type repeatedly
   * when many paths lead from it back to the same types whose search is in progress. A type and
   * arguments can have several results, one for each set of types whose search was in progress when
   * it was computed. {@link #inheritedMemberType} clears this map when the outermost call
   * completes.
   */
  private final IdentityHashMap<
          TypeDeclaration<?>, Map<InheritedMemberTypeKey, List<CycleCutResult>>>
      inheritedMemberTypesCycleCache = new IdentityHashMap<>();

  /**
   * The number of results that {@link #inheritedMemberType} has computed, during the current
   * outermost call, and that cyclic inheritance cut short. {@link #inheritedMemberType} resets it
   * when an outermost call starts.
   */
  private int inheritanceCycleCutCount = 0;

  /**
   * True if {@link #inheritedMemberType} has reported, during the current outermost call, that it
   * reached {@link #MAX_CYCLE_CUT_RESULTS}. It is separate from {@link #inheritanceCycleCutCount},
   * which can exceed the limit before a search first refuses to continue, because a search that was
   * already in progress when the count reached the limit still records its result when it
   * completes. {@link #inheritedMemberType} resets it when an outermost call starts.
   */
  private boolean inheritanceCycleCutLimitReported = false;

  /**
   * The maximum number of results, cut short by cyclic inheritance, that {@link
   * #inheritedMemberType} computes during one outermost call. A result that is cut short can be
   * reused only when the same types are in progress (see {@link #isReusable(CycleCutResult)}), and
   * many paths through a cyclic hierarchy can reach a type, each with different types in progress,
   * so the number of such results can be exponential in the size of the hierarchy. Once this many
   * have been computed, the search gives up, reports that on the standard error stream, and the
   * member type that it seeks is undetermined. Cyclic inheritance is illegal, so a well-formed stub
   * file never reaches this limit.
   */
  private static final int MAX_CYCLE_CUT_RESULTS = 1000;

  /**
   * A result of {@link #inheritedMemberType} that cyclic inheritance cut short.
   *
   * @param cached the result, together with the type declarations whose inherited member types
   *     {@link #inheritedMemberType} sought while computing it
   * @param inProgress the type declarations that {@code cached.visited()} records and whose search
   *     was in progress, in {@link #inheritanceVisiting}, when the computation completed, without
   *     duplicates. Cyclic inheritance cut the computation short at them.
   */
  private record CycleCutResult(
      Cached<@Nullable Object> cached, List<TypeDeclaration<?>> inProgress) {}

  /**
   * The arguments of {@link #inheritedMemberType}, other than the type declaration.
   *
   * @param identifier the simple name of a member type
   * @param mixedPackages true if the type declaration and its subtypes along the inheritance path
   *     are not all in one package
   */
  private record InheritedMemberTypeKey(@Identifier String identifier, boolean mixedPackages) {}

  /**
   * Creates a new ToIndexFileConverter for one compilation unit of a stub file. The converter does
   * not consider the types that other compilation units of the stub file declare.
   *
   * <p>The given package and imports apply only to a name in a detached node, which is not part of
   * any compilation unit. The converter resolves a name in a node that is part of a compilation
   * unit with that compilation unit's own package and imports.
   *
   * @param detachedPkgDecl the AST node for the package declaration of a detached node
   * @param detachedImportDecls the AST nodes for the import declarations of a detached node
   * @param scene scene for visitor methods to fill in
   */
  public ToIndexFileConverter(
      @Nullable PackageDeclaration detachedPkgDecl,
      List<ImportDeclaration> detachedImportDecls,
      AScene scene) {
    this(ImportContext.of(detachedPkgDecl, detachedImportDecls), Collections.emptyList(), scene);
  }

  /**
   * Creates a new ToIndexFileConverter.
   *
   * @param detachedImportContext the package and imports for a name in a detached node, which is
   *     not part of any compilation unit
   * @param compilationUnits the compilation units of a stub file, or an empty list if the converter
   *     does not consider the types that other compilation units declare
   * @param scene scene for visitor methods to fill in
   */
  private ToIndexFileConverter(
      ImportContext detachedImportContext, List<CompilationUnit> compilationUnits, AScene scene) {
    this.scene = scene;
    this.detachedImportContext = detachedImportContext;
    for (CompilationUnit cu : compilationUnits) {
      ImportContext cuContext = ImportContext.of(cu);
      importContexts.put(cu, cuContext);
      String pkg = cuContext.pkgName();
      if (pkg != null) {
        compilationUnitsByPackage.computeIfAbsent(pkg, k -> new ArrayList<>()).add(cu);
      }
    }
  }

  /**
   * Returns the import context of the given compilation unit of the stub file.
   *
   * @param cu a compilation unit of the stub file, or null for a detached node
   * @return the package and imports of {@code cu}
   */
  private ImportContext importContext(@Nullable CompilationUnit cu) {
    return cu == null
        ? detachedImportContext
        : importContexts.computeIfAbsent(cu, ImportContext::of);
  }

  /**
   * Parses stub files and writes out equivalent JAIFs. Note that the results do not include
   * annotation definitions, for which stubfiles do not generally provide complete information.
   *
   * @param args name of JAIF with annotation definition, followed by names of stub files to be
   *     converted (if none given, program reads from standard input)
   */
  public static void main(String[] args) {
    if (args.length < 1) {
      System.err.println("usage: java ToIndexFileConverter myfile.jaif [stubfile...]");
      System.err.println("(myfile.jaif contains needed annotation definitions)");
      System.exit(1);
    }

    AScene scene = new AScene();
    try {
      // args[0] is a jaif file with needed annotation definitions
      IndexFileParser.parseFile(args[0], scene);

      if (args.length == 1) {
        convert(scene, System.in, System.out);
        return;
      }

      for (int i = 1; i < args.length; i++) {
        String f0 = args[i];
        String f1 = (f0.endsWith(".astub") ? f0.substring(0, f0.length() - 6) : f0) + ".jaif";
        try (InputStream in = new BufferedInputStream(Files.newInputStream(Paths.get(f0)));
            OutputStream out = new BufferedOutputStream(new FileOutputStream(f1)); ) {
          convert(new AScene(scene), in, out);
        }
      }
    } catch (Throwable e) {
      e.printStackTrace();
      System.exit(1);
    }
  }

  /**
   * Augments the given scene with information from a stub file, reading stubs from an input stream
   * and writing a JAIF to an output stream.
   *
   * @param scene the initial scene
   * @param in stubfile contents
   * @param out the output stream for the JAIF file that holds the augmented scene
   * @throws ParseException if the stub file cannot be parsed
   * @throws DefException if two different definitions of the same annotation cannot be unified
   * @throws IOException if there is trouble with file reading or writing
   */
  // Not private, so that tests can call it.
  static void convert(AScene scene, InputStream in, OutputStream out)
      throws IOException, DefException, ParseException {
    StubUnit iu;
    try {
      iu = StaticJavaParserUtil.parseStubUnit(in);
    } catch (ParseProblemException e) {
      iu = null;
      throw new BugInCF(
          "ToIndexFileConverter: exception from JavaParser.parseStubUnit for InputStream."
              + System.lineSeparator()
              + "Problem message with problems encountered: "
              + e.getMessage());
    }
    extractScene(iu, scene);
    try (Writer w = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8))) {
      IndexFileWriter.write(scene, w);
    }
  }

  /**
   * Entry point of recursive-descent IndexUnit to AScene transformer. It operates by visiting the
   * stub and scene in parallel, descending into them in the same way. It augments the existing
   * scene (it does not create a new scene).
   *
   * @param iu {@link StubUnit} representing stubfile
   * @param scene the scene to augment with the annotations in {@code iu}
   */
  private static void extractScene(StubUnit iu, AScene scene) {
    // Every name is written in a compilation unit, whose package and imports apply to it.
    ToIndexFileConverter converter =
        new ToIndexFileConverter(ImportContext.of(null, null), iu.getCompilationUnits(), scene);
    for (CompilationUnit cu : iu.getCompilationUnits()) {
      NodeList<TypeDeclaration<?>> typeDecls = cu.getTypes();
      String pkgName = converter.importContext(cu).pkgName();
      if (typeDecls != null && pkgName != null) {
        for (TypeDeclaration<?> typeDecl : typeDecls) {
          String name = pkgName + "." + typeDecl.getNameAsString();
          typeDecl.accept(converter, scene.classes.getVivify(name));
        }
      }
    }
  }

  /**
   * Builds a simplified annotation from its declaration. Only the name is included, because
   * stubfiles do not generally have access to the full definitions of annotations.
   *
   * @param expr an annotation expression, such as {@code @Nullable}
   * @return a simplified annotation with only the name, or null if the annotation is synthetic
   */
  private static @Nullable Annotation extractAnnotation(AnnotationExpr expr) {
    String exprName = expr.toString().substring(1); // leave off leading '@'

    // Eliminate jdk.Profile+Annotation, a synthetic annotation that
    // the JDK adds, apparently for profiling.
    if (exprName.contains("+")) {
      return null;
    }
    @SuppressWarnings("signature") // special case for annotations containing "+"
    AnnotationDef def =
        new AnnotationDef(
            exprName,
            Collections.emptyMap(),
            "ToIndexFileConverter.extractAnnotation(" + expr + ")");
    return new Annotation(def, Collections.emptyMap());
  }

  /**
   * Adds annotations to a scene element, omitting any that {@link #extractAnnotation} discards.
   *
   * @param exprs annotations
   * @param elem the scene element to which to add the annotations
   */
  private static void addAnnotations(List<AnnotationExpr> exprs, AElement elem) {
    for (AnnotationExpr expr : exprs) {
      Annotation anno = extractAnnotation(expr);
      if (anno != null) {
        elem.tlAnnotationsHere.add(anno);
      }
    }
  }

  @Override
  public Void visit(AnnotationDeclaration decl, AElement elem) {
    return null;
  }

  @Override
  public Void visit(BlockStmt stmt, AElement elem) {
    return null;
    // super.visit(stmt, elem);
  }

  @Override
  public Void visit(ClassOrInterfaceDeclaration decl, AElement elem) {
    AClass clazz = classFor(decl, elem);
    visitDecl(decl, clazz);
    return super.visit(decl, clazz);
  }

  @Override
  public Void visit(ConstructorDeclaration decl, AElement elem) {
    List<Parameter> params = decl.getParameters();
    BlockStmt body = decl.getBody();
    StringBuilder sb = new StringBuilder("<init>(");
    AClass clazz = (AClass) elem;
    AMethod method;

    // Some of the methods in the generated parser use null to represent an empty list.
    List<Type> paramTypes = new ArrayList<>();
    if (params != null) {
      for (Parameter param : params) {
        paramTypes.add(parameterType(param));
        sb.append(parameterJVML(param));
      }
    }
    sb.append(")V");
    method = clazz.methods.getVivify(sb.toString());
    // A type annotation on a constructor declaration applies to the type of the constructed object.
    visitDeclAndTypeAnnotations(
        decl.getAnnotations(),
        ElementType.CONSTRUCTOR,
        method,
        new ClassOrInterfaceType().setName(decl.getNameAsString()),
        method.returnType);
    if (params != null) {
      for (int i = 0; i < params.size(); i++) {
        visitParameter(params.get(i), paramTypes.get(i), method.parameters.getVivify(i));
      }
    }
    visitReceiverParameter(decl, method);
    return body == null ? null : body.accept(this, method);
    // return super.visit(decl, elem);
  }

  @Override
  public Void visit(EnumConstantDeclaration decl, AElement elem) {
    AField field = ((AClass) elem).fields.getVivify(decl.getNameAsString());
    visitDecl(decl, field);
    // Do not visit the arguments or the class body.  A class body declares an anonymous class,
    // whose members do not belong to the field.
    return null;
  }

  @Override
  public Void visit(EnumDeclaration decl, AElement elem) {
    AClass clazz = classFor(decl, elem);
    visitDecl(decl, clazz);
    return super.visit(decl, clazz);
  }

  @Override
  public Void visit(RecordDeclaration decl, AElement elem) {
    AClass clazz = classFor(decl, elem);
    visitDecl(decl, clazz);
    return super.visit(decl, clazz);
  }

  @Override
  public Void visit(FieldDeclaration decl, AElement elem) {
    for (VariableDeclarator v : decl.getVariables()) {
      AClass clazz = (AClass) elem;
      AField field = clazz.fields.getVivify(v.getNameAsString());
      visitType(v.getType(), field.type);
      visitDeclAndTypeAnnotations(
          decl.getAnnotations(), ElementType.FIELD, field, v.getType(), field.type);
    }
    return null;
  }

  @Override
  public Void visit(InitializerDeclaration decl, AElement elem) {
    BlockStmt block = decl.getBody();
    AClass clazz = (AClass) elem;
    block.accept(this, clazz.methods.getVivify(decl.isStatic() ? "<clinit>" : "<init>"));
    return null;
  }

  @Override
  public Void visit(MethodDeclaration decl, AElement elem) {
    Type type = decl.getType();
    List<Parameter> params = decl.getParameters();
    List<TypeParameter> typeParams = decl.getTypeParameters();
    BlockStmt body = decl.getBody().orElse(null);
    StringBuilder sb = new StringBuilder(decl.getNameAsString()).append('(');
    AClass clazz = (AClass) elem;
    AMethod method;
    List<Type> paramTypes = new ArrayList<>();
    if (params != null) {
      for (Parameter param : params) {
        paramTypes.add(parameterType(param));
        sb.append(parameterJVML(param));
      }
    }
    sb.append(')').append(getJVML(type));
    method = clazz.methods.getVivify(sb.toString());
    visitType(type, method.returnType);
    visitDeclAndTypeAnnotations(
        decl.getAnnotations(), ElementType.METHOD, method, type, method.returnType);
    if (params != null) {
      for (int i = 0; i < params.size(); i++) {
        visitParameter(params.get(i), paramTypes.get(i), method.parameters.getVivify(i));
      }
    }
    visitReceiverParameter(decl, method);
    if (typeParams != null) {
      for (int i = 0; i < typeParams.size(); i++) {
        TypeParameter typeParam = typeParams.get(i);
        List<ClassOrInterfaceType> bounds = typeParam.getTypeBound();
        if (bounds != null) {
          for (int j = 0; j < bounds.size(); j++) {
            ClassOrInterfaceType bound = bounds.get(j);
            BoundLocation loc = new BoundLocation(i, j);
            bound.accept(this, method.bounds.getVivify(loc));
          }
        }
      }
    }
    return body == null ? null : body.accept(this, method);
  }

  @Override
  public Void visit(ObjectCreationExpr expr, AElement elem) {
    ClassOrInterfaceType type = expr.getType();
    AClass clazz = scene.classes.getVivify(type.getNameAsString());
    Expression scope = expr.getScope().orElse(null);
    List<Type> typeArgs = expr.getTypeArguments().orElse(null);
    List<Expression> args = expr.getArguments();
    NodeList<BodyDeclaration<?>> bodyDecls = expr.getAnonymousClassBody().orElse(null);
    if (scope != null) {
      scope.accept(this, elem);
    }
    if (args != null) {
      for (Expression arg : args) {
        arg.accept(this, elem);
      }
    }
    if (typeArgs != null) {
      for (Type typeArg : typeArgs) {
        typeArg.accept(this, elem);
      }
    }
    type.accept(this, clazz);
    if (bodyDecls != null) {
      for (BodyDeclaration<?> decl : bodyDecls) {
        decl.accept(this, clazz);
      }
    }
    return null;
  }

  @Override
  public Void visit(VariableDeclarationExpr expr, AElement elem) {
    List<AnnotationExpr> annos = expr.getAnnotations();
    AMethod method = (AMethod) elem;
    List<VariableDeclarator> varDecls = expr.getVariables();
    for (int i = 0; i < varDecls.size(); i++) {
      VariableDeclarator decl = varDecls.get(i);
      LocalLocation loc = new LocalLocation(i, decl.getNameAsString());
      AField field = method.body.locals.getVivify(loc);
      visitType(decl.getType(), field.type);
      visitDeclAndTypeAnnotations(
          annos, ElementType.LOCAL_VARIABLE, field, decl.getType(), field.type);
    }
    return null;
  }

  /**
   * Returns the scene element for a type declaration.
   *
   * @param decl a type declaration
   * @param elem the scene element for {@code decl} if it is a top-level type, or for its enclosing
   *     type if it is a nested type
   * @return the scene element for {@code decl}
   */
  private AClass classFor(TypeDeclaration<?> decl, AElement elem) {
    AClass clazz = (AClass) elem;
    if (!decl.isNestedType()) {
      return clazz;
    }
    return scene.classes.getVivify(clazz.className + "$" + decl.getNameAsString());
  }

  /**
   * Copies information from an AST declaration node to an {@link ADeclaration}. Called by visitors
   * for BodyDeclaration subclasses.
   *
   * @param decl the AST declaration node to inspect
   * @param elem destination declaration element
   * @return null
   */
  private Void visitDecl(BodyDeclaration<?> decl, ADeclaration elem) {
    addAnnotations(decl.getAnnotations(), elem);
    return null;
  }

  /**
   * Copies information from a method's or constructor's receiver parameter, if it has one, to the
   * receiver's scene element.
   *
   * @param decl a method or constructor declaration
   * @param method the scene element for {@code decl}
   */
  private void visitReceiverParameter(CallableDeclaration<?> decl, AMethod method) {
    Optional<ReceiverParameter> rcvrParam = decl.getReceiverParameter();
    if (rcvrParam.isPresent()) {
      addAnnotations(rcvrParam.get().getAnnotations(), method.receiver.type);
      visitType(rcvrParam.get().getType(), method.receiver.type);
    }
  }

  /**
   * Copies information from a formal parameter to an {@link AField}.
   *
   * @param param a formal parameter
   * @param type the type of {@code param}, as returned by {@link #parameterType}
   * @param field the scene element for {@code param}
   */
  private void visitParameter(Parameter param, Type type, AField field) {
    visitType(type, field.type);
    visitDeclAndTypeAnnotations(
        param.getAnnotations(), ElementType.PARAMETER, field, type, field.type);
  }

  /**
   * Returns a formal parameter's type. For a varargs parameter, that is an array type, which bears
   * the annotations that precede the {@code ...}.
   *
   * @param param a formal parameter
   * @return the type of {@code param}
   */
  private static Type parameterType(Parameter param) {
    if (!param.isVarArgs()) {
      return param.getType();
    }
    // For a varargs parameter, `getType()` is the element type.  Wrap copies of it and of the
    // annotations, because making a node part of the array type would remove it from the parameter.
    NodeList<AnnotationExpr> annos = new NodeList<>();
    for (AnnotationExpr anno : param.getVarArgsAnnotations()) {
      annos.add(anno.clone());
    }
    return new ArrayType(param.getType().clone(), ArrayType.Origin.TYPE, annos);
  }

  /**
   * Returns a formal parameter's JVML representation. Unlike {@code getJVML(parameterType(param))},
   * this resolves the type in the context of the parameter's declaration. For a varargs parameter,
   * {@link #parameterType} returns a copy of the element type that is not part of the AST, so
   * resolving that copy would not consider the declarations that enclose the parameter.
   *
   * @param param a formal parameter
   * @return the JVML representation of the type of {@code param}
   */
  private String parameterJVML(Parameter param) {
    String elementJVML = getJVML(param.getType());
    return param.isVarArgs() ? "[" + elementJVML : elementJVML;
  }

  /**
   * Copies the annotations that precede a declaration's type to the declaration, to the type, or to
   * both.
   *
   * <p>Such an annotation is a declaration annotation, a type annotation, or both, according to its
   * {@code @Target} (JLS 9.7.4). As a type annotation, it applies to the innermost component type
   * of an array type: in {@code @A String[]}, {@code @A} annotates {@code String}. It is not a type
   * annotation if {@code type} is {@code void}. An annotation that is not a type annotation is
   * recorded as a declaration annotation, even if its {@code @Target} cannot be determined or does
   * not permit the declaration.
   *
   * @param exprs the annotations that precede the declaration's type
   * @param declTarget the kind of declaration, such as {@link ElementType#FIELD}
   * @param decl the scene element for the declaration
   * @param type the declared type
   * @param typeElem the scene element for {@code type}
   */
  private void visitDeclAndTypeAnnotations(
      List<AnnotationExpr> exprs,
      ElementType declTarget,
      ADeclaration decl,
      Type type,
      ATypeElement typeElem) {
    List<TypePathEntry> elementLoc =
        Collections.nCopies(type.getArrayLevel(), TypePathEntry.ARRAY_ELEMENT);
    for (AnnotationExpr expr : exprs) {
      Annotation anno = extractAnnotation(expr);
      if (anno == null) {
        continue;
      }
      List<ElementType> targets = getTargets(expr);
      if (targets != null && targets.contains(ElementType.TYPE_USE) && !type.isVoidType()) {
        ATypeElement elementType =
            elementLoc.isEmpty() ? typeElem : typeElem.innerTypes.getVivify(elementLoc);
        elementType.tlAnnotationsHere.add(anno);
        if (targets.contains(declTarget)) {
          decl.tlAnnotationsHere.add(anno);
        }
      } else {
        decl.tlAnnotationsHere.add(anno);
      }
    }
  }

  /**
   * Returns the element types in the {@code @Target} meta-annotation of the annotation interface
   * that an annotation instantiates.
   *
   * @param expr an annotation
   * @return the element types in the {@code @Target} meta-annotation of {@code expr}'s annotation
   *     interface, or null if that interface cannot be loaded or read or has no {@code @Target}, or
   *     if {@code expr}'s name denotes a type parameter
   */
  private @Nullable List<ElementType> getTargets(AnnotationExpr expr) {
    @SuppressWarnings("signature") // https://tinyurl.com/cfissue/658 for getNameAsString
    @FullyQualifiedName String name = expr.getNameAsString();
    @Identifier String[] identifiers = identifiers(name);
    Object declaration = enclosingDeclaration(expr, identifiers);
    if (declaration instanceof TypeParameter) {
      // A type parameter is not an annotation interface.
      return null;
    }
    // A guess could be the binary name of an unrelated class, such as a top-level class whose name
    // contains `$`, whose `@Target` this method would then read.  Without a binary name, the
    // targets are unknown, so the caller treats the annotation as a declaration annotation.
    String binaryName = classBinaryName(expr, declaration, name, identifiers, false);
    if (binaryName == null) {
      return null;
    }
    if (getTargetsCache.containsKey(binaryName)) {
      return getTargetsCache.get(binaryName);
    }
    Class<?> annoClass;
    try {
      annoClass = loadClass(binaryName);
    } catch (ClassFormatError e) {
      // The class file of the annotation interface cannot be read, such as because its version is
      // too new for this JVM.  Its targets are unknown, so the caller treats the annotation as a
      // declaration annotation.
      annoClass = null;
    }
    Target target = annoClass == null ? null : annoClass.getAnnotation(Target.class);
    List<ElementType> result = target == null ? null : Arrays.asList(target.value());
    getTargetsCache.put(binaryName, result);
    return result;
  }

  /**
   * Copies information from an AST type node to an {@link ATypeElement}.
   *
   * @param type the AST Type node to inspect
   * @param elem destination type element
   * @return null
   */
  private Void visitType(Type type, ATypeElement elem) {
    addAnnotations(type.getAnnotations(), elem);
    visitInnerTypes(type, elem);
    return null;
  }

  /**
   * Copies information from an AST type node's inner type nodes to an {@link ATypeElement}.
   *
   * @param type the AST Type node to inspect
   * @param elem destination type element
   */
  @SuppressWarnings("NotJavadoc") // Error Prone flags Javadoc comments on local class methods.
  private static Void visitInnerTypes(Type type, ATypeElement elem) {
    return type.accept(
        new GenericVisitorAdapter<Void, List<TypePathEntry>>() {
          @Override
          public Void visit(ClassOrInterfaceType type, List<TypePathEntry> loc) {
            if (type.getTypeArguments().isPresent()) {
              List<Type> typeArgs = type.getTypeArguments().get();
              for (int i = 0; i < typeArgs.size(); i++) {
                Type inner = typeArgs.get(i);
                List<TypePathEntry> ext = extendedTypePath(loc, TYPE_ARGUMENT, i);
                visitInnerType(inner, ext);
              }
            }
            return null;
          }

          @Override
          public Void visit(ArrayType type, List<TypePathEntry> loc) {
            // The annotations on `type` itself apply to the array type, whose type path is `loc`;
            // the caller has already recorded them.  This method handles the component type, which
            // is one ARRAY_ELEMENT step deeper.  A multi-dimensional array is a nest of ArrayType
            // nodes, so one step per call suffices.
            List<TypePathEntry> ext = extendedTypePath(loc, ARRAY_ELEMENT, 0);
            visitInnerType(type.getComponentType(), ext);
            return null;
          }

          @Override
          public Void visit(WildcardType type, List<TypePathEntry> loc) {
            ReferenceType lower = type.getExtendedType().orElse(null);
            ReferenceType upper = type.getSuperType().orElse(null);
            if (lower != null) {
              List<TypePathEntry> ext = extendedTypePath(loc, WILDCARD_BOUND, 0);
              visitInnerType(lower, ext);
            }
            if (upper != null) {
              List<TypePathEntry> ext = extendedTypePath(loc, WILDCARD_BOUND, 0);
              visitInnerType(upper, ext);
            }
            return null;
          }

          /**
           * Copies information from an AST inner type node to an {@link ATypeElement}, then
           * descends into the inner type's own inner types.
           *
           * @param type the AST node for the inner type
           * @param loc the type path of {@code type}
           */
          private void visitInnerType(Type type, List<TypePathEntry> loc) {
            for (AnnotationExpr expr : type.getAnnotations()) {
              Annotation anno = extractAnnotation(expr);
              if (anno != null) {
                // Vivify the entry for `loc` only when there is an annotation to put in it.  An
                // entry with no annotations would be written to the JAIF as a content-free
                // `inner-type` line.
                elem.innerTypes.getVivify(loc).tlAnnotationsHere.add(anno);
              }
            }
            // Descend into the type's own inner types, exactly once, whether or not the type
            // itself is annotated.
            type.accept(this, loc);
          }

          /**
           * Extends type path by one element.
           *
           * @see TypePathEntry(int, int)
           */
          private List<TypePathEntry> extendedTypePath(List<TypePathEntry> loc, int tag, int arg) {
            List<TypePathEntry> path = new ArrayList<>(loc.size() + 1);
            path.addAll(loc);
            path.add(TypePathEntry.create(tag, arg));
            return path;
          }
        },
        Collections.emptyList());
  }

  /**
   * Computes a type's JVML representation: its field descriptor, such as {@code I} for {@code int}
   * or {@code [[Ljava/lang/String;} for {@code String[][]}. For {@code void}, the result is {@code
   * V}.
   *
   * @param type the type
   * @return the type's JVML representation
   */
  // Not private, so that it can be tested.
  String getJVML(Type type) {
    return type.accept(
        new GenericVisitorAdapter<String, Void>() {
          // The type parameters whose erasure is being computed.  It prevents infinite recursion
          // on a malformed stub file whose bounds are cyclic, as in `<T extends U, U extends T>`.
          private final Set<TypeParameter> visiting =
              Collections.newSetFromMap(new IdentityHashMap<>());

          @Override
          public String visit(ClassOrInterfaceType type, Void v) {
            // Use the name together with its scope, so that a qualified name such as
            // `java.util.List` or `Map.Entry` is not truncated to its last identifier.
            @SuppressWarnings("signature") // https://tinyurl.com/cfissue/658 for getNameWithScope
            @FullyQualifiedName String typeName = type.getNameWithScope();
            @Identifier String[] identifiers = identifiers(typeName);
            Object declaration = enclosingDeclaration(type, identifiers);
            if (declaration instanceof TypeParameter typeParam) {
              // The JVML descriptor uses the erasure, which is the first bound, or Object if
              // the type parameter has no bound.
              NodeList<ClassOrInterfaceType> bounds = typeParam.getTypeBound();
              if (bounds.isEmpty() || !visiting.add(typeParam)) {
                return "Ljava/lang/Object;";
              }
              String result = bounds.get(0).accept(this, null);
              visiting.remove(typeParam);
              return result;
            }
            String name = classBinaryName(type, declaration, typeName, identifiers);
            if (name == null) {
              name = typeName;
            }
            return "L" + name.replace('.', '/') + ";";
          }

          @Override
          public String visit(PrimitiveType type, Void v) {
            return switch (type.getType()) {
              case BOOLEAN -> "Z";
              case BYTE -> "B";
              case CHAR -> "C";
              case DOUBLE -> "D";
              case FLOAT -> "F";
              case INT -> "I";
              case LONG -> "J";
              case SHORT -> "S";
              default -> throw new BugInCF("unknown primitive type " + type);
            };
          }

          @Override
          public String visit(ArrayType type, Void v) {
            String typeName = type.getElementType().accept(this, null);
            StringBuilder sb = new StringBuilder();
            int n = type.getArrayLevel();
            sb.append("[".repeat(Math.max(0, n)));
            sb.append(typeName);
            return sb.toString();
          }

          @Override
          public String visit(VoidType type, Void v) {
            return "V";
          }

          @Override
          public String visit(WildcardType type, Void v) {
            // The erasure of a wildcard is the erasure of its upper bound.  The upper bound of an
            // unbounded wildcard, and of a "super" wildcard, is Object.
            ReferenceType extendedType = type.getExtendedType().orElse(null);
            if (extendedType == null) {
              return "Ljava/lang/Object;";
            }
            return extendedType.accept(this, null);
          }
        },
        null);
  }

  /**
   * Returns the identifiers of {@code name}, in order. For example, the identifiers of {@code
   * Map.Entry} are {@code Map} and {@code Entry}.
   *
   * @param name a type name, not an array type
   * @return the identifiers of {@code name}
   */
  @SuppressWarnings("signature") // the parts of a non-array fully qualified name are identifiers
  private static @Identifier String[] identifiers(@FullyQualifiedName String name) {
    return name.split("\\.", -1);
  }

  /**
   * Returns the binary name of the class that a type name denotes at a given node of the stub file.
   * A type that the stub file declares shadows an import and a type on the classpath.
   *
   * @param node a node in the stub file's AST, where {@code name} is written
   * @param declaration the declaration of a type that the first element of {@code identifiers}
   *     denotes, as {@link #enclosingDeclaration} returns it, {@link
   *     UndeterminedMemberType#INSTANCE} if that cannot be determined, or null if it denotes no
   *     type in scope; not a type parameter
   * @param name a type name as written in Java source, not necessarily fully qualified, such as
   *     {@code Entry}, {@code Map.Entry}, or {@code java.util.Map.Entry}
   * @param identifiers {@code name}, split at its {@code .} separators
   * @return the binary name of the class that {@code name} denotes, or null if it is not found or
   *     cannot be determined
   */
  private @Nullable @BinaryName String classBinaryName(
      Node node,
      @Nullable Object declaration,
      @FullyQualifiedName String name,
      @Identifier String[] identifiers) {
    return classBinaryName(node, declaration, name, identifiers, true);
  }

  /**
   * Returns the binary name of the class that a type name denotes at a given node of the stub file,
   * as {@link #classBinaryName(Node, Object, String, String[])} does. If {@code guess} is false,
   * the result is instead null wherever that method would guess a binary name because an identifier
   * names no member type, including a guess that an import on demand of a stub-declared type
   * yields. Such a guess could be the binary name of an unrelated class, such as a top-level class
   * whose name contains {@code $}, so a caller that reads the class with the resulting name must
   * not guess.
   *
   * @param node a node in the stub file's AST, where {@code name} is written
   * @param declaration the declaration of a type that the first element of {@code identifiers}
   *     denotes, as {@link #enclosingDeclaration} returns it, {@link
   *     UndeterminedMemberType#INSTANCE} if that cannot be determined, or null if it denotes no
   *     type in scope; not a type parameter
   * @param name a type name as written in Java source, not necessarily fully qualified
   * @param identifiers {@code name}, split at its {@code .} separators
   * @param guess whether to guess a binary name when an identifier names no member type of the type
   *     that {@code declaration} denotes or of one of its member types
   * @return the binary name of the class that {@code name} denotes, or null if it cannot be
   *     determined or if {@code guess} is false and an identifier names no member type
   */
  private @Nullable @BinaryName String classBinaryName(
      Node node,
      @Nullable Object declaration,
      @FullyQualifiedName String name,
      @Identifier String[] identifiers,
      boolean guess) {
    try {
      return classBinaryNameOrThrow(node, declaration, name, identifiers, guess);
    } catch (UndeterminedNameException e) {
      return null;
    }
  }

  /**
   * Returns the binary name of the class that a type name denotes at a given node of the stub file,
   * as {@link #classBinaryName(Node, Object, String, String[], boolean)} does, but throws an
   * exception rather than returning null if that type cannot be determined.
   *
   * @param node a node in the stub file's AST, where {@code name} is written
   * @param declaration the declaration of a type that the first element of {@code identifiers}
   *     denotes, as {@link #enclosingDeclaration} returns it, {@link
   *     UndeterminedMemberType#INSTANCE} if that cannot be determined, or null if it denotes no
   *     type in scope; not a type parameter
   * @param name a type name as written in Java source, not necessarily fully qualified, such as
   *     {@code Entry}, {@code Map.Entry}, or {@code java.util.Map.Entry}
   * @param identifiers {@code name}, split at its {@code .} separators
   * @param guess whether to guess a binary name when an identifier names no member type of the type
   *     that {@code declaration} denotes or of one of its member types
   * @return the binary name of the class that {@code name} denotes, or null if it is not found or
   *     if {@code guess} is false and an identifier names no member type
   * @throws UndeterminedNameException if the type that {@code name} denotes, or whether it denotes
   *     one, cannot be determined
   */
  private @Nullable @BinaryName String classBinaryNameOrThrow(
      Node node,
      @Nullable Object declaration,
      @FullyQualifiedName String name,
      @Identifier String[] identifiers,
      boolean guess) {
    if (declaration instanceof TypeDeclaration<?> typeDecl) {
      return memberBinaryName(typeDecl, identifiers, 1, guess);
    } else if (declaration instanceof Class<?> clazz) {
      return classMemberBinaryName(clazz, identifiers, 1, guess);
    } else if (declaration instanceof UnloadableMemberType unloadable) {
      // A guess for a later identifier could be the binary name of an unrelated class, such as a
      // top-level class whose name contains `$`, whose annotation targets or members the converter
      // would then read, so accept only member types that the class files declare.
      String result = unloadableMemberBinaryName(unloadable.binaryName(), identifiers, 1);
      if (result == null) {
        throw new UndeterminedNameException();
      }
      return result;
    } else if (declaration instanceof UndeterminedMemberType) {
      // An enclosing type might inherit a member type that `name` denotes, so an import or a type
      // in an outer scope might not be the type that `name` denotes.
      throw new UndeterminedNameException();
    }
    return resolve(name, node.findCompilationUnit().orElse(null), guess);
  }

  /**
   * Returns the binary name, qualified by its package, of the given type declaration of the stub
   * file. For example, if the stub file declares, in package {@code p}, a top-level class {@code B}
   * containing a nested class {@code C}, then this method maps the declaration of {@code C} to
   * {@code "p.B$C"}.
   *
   * @param declaration a type declaration in the stub file
   * @return the binary name of {@code declaration}
   */
  @SuppressWarnings("signature") // a package name, a dot, and a binary name without its package
  private @BinaryName String qualifiedStubBinaryName(TypeDeclaration<?> declaration) {
    String pkg = stubPackage(declaration);
    String binaryName = stubBinaryName(declaration);
    return pkg.isEmpty() ? binaryName : pkg + "." + binaryName;
  }

  /**
   * If the stub file, in any of its compilation units, declares a top-level type whose fully
   * qualified name is {@code fqName} or is a prefix of {@code fqName} that a {@code .} follows,
   * returns the binary name of the type that {@code fqName} names; otherwise returns null. As for
   * {@link #declaredInPackage}, the result is non-null even if a later identifier of {@code fqName}
   * names no member type, unless {@code guess} is false.
   *
   * @param cu the stub file's compilation unit in which the name is written
   * @param fqName a fully qualified type name
   * @param guess whether to guess a binary name when an identifier names no member type
   * @return the binary name of the type that {@code fqName} names, or null if no prefix of {@code
   *     fqName} is the fully qualified name of a top-level type that the stub file declares
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   * @throws GuessedNameException if {@code guess} is false and an identifier names no member type
   */
  @SuppressWarnings("signature") // the parts of a fully qualified name before and after a dot
  private @Nullable @BinaryName String declaredInStubFile(
      CompilationUnit cu, @FullyQualifiedName String fqName, boolean guess) {
    // A fully qualified name does not indicate which of its identifiers name packages and which
    // name types.  As in Java (JLS 6.5.5.2), the shortest prefix of `fqName` that is a package and
    // that is followed by a top-level type of that package determines the type.
    if (importContext(cu).pkgName() == null) {
      String result = declaredInPackage(cu, null, fqName, guess);
      if (result != null) {
        return result;
      }
    }
    for (int dot = fqName.indexOf('.'); dot != -1; dot = fqName.indexOf('.', dot + 1)) {
      String result =
          declaredInPackage(cu, fqName.substring(0, dot), fqName.substring(dot + 1), guess);
      if (result != null) {
        return result;
      }
    }
    return null;
  }

  /**
   * If the stub file declares, in package {@code pkg}, a top-level type whose simple name is the
   * first identifier of {@code relativeName}, returns the binary name of the type that {@code
   * relativeName} names; otherwise returns null. The first identifier of {@code relativeName} names
   * a top-level type of {@code pkg}, not a subpackage.
   *
   * <p>The result is non-null even if a later identifier of {@code relativeName} names no member
   * type. For example, if {@code pkg} is {@code p} and {@code relativeName} is {@code B.Missing},
   * and the stub file declares a class {@code B} in package {@code p} that neither declares nor
   * inherits a member type {@code Missing}, then the result is {@code p.B$Missing}. If {@code
   * guess} is false, this method instead throws {@link GuessedNameException} in that case: the
   * first identifier names a stub-declared type, so the name denotes no other type.
   *
   * @param cu the stub file's compilation unit in which the name is written
   * @param pkg a package name, or null for the unnamed package
   * @param relativeName a type name relative to {@code pkg}
   * @param guess whether to guess a binary name when an identifier names no member type
   * @return the binary name of the type that {@code relativeName} names, or null if the stub file
   *     declares, in {@code pkg}, no top-level type whose simple name is the first identifier of
   *     {@code relativeName}
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   * @throws GuessedNameException if {@code guess} is false and an identifier names no member type
   */
  private @Nullable @BinaryName String declaredInPackage(
      CompilationUnit cu,
      @Nullable @DotSeparatedIdentifiers String pkg,
      @FullyQualifiedName String relativeName,
      boolean guess) {
    @Identifier String[] identifiers = identifiers(relativeName);
    TypeDeclaration<?> topLevel = stubTopLevelType(cu, pkg, identifiers[0]);
    if (topLevel == null) {
      return null;
    }
    String result = memberBinaryName(topLevel, identifiers, 1, guess);
    if (result == null) {
      throw new GuessedNameException();
    }
    return result;
  }

  /**
   * Returns the type declaration of the stub file that {@code fqName} names. The first identifiers
   * of {@code fqName} are found as for {@link #declaredInStubFile}, and each later identifier names
   * a member type that the stub file declares, or that a type inherits from a supertype that the
   * stub file declares. Unlike {@link #declaredInStubFile}, this method never guesses: it returns
   * null if an identifier names no such member type.
   *
   * @param cu the stub file's compilation unit in which the name is written
   * @param fqName a fully qualified type name
   * @return the type declaration of the stub file that {@code fqName} names, or null if there is
   *     none
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  @SuppressWarnings("signature") // the parts of a fully qualified name before and after a dot
  private @Nullable TypeDeclaration<?> stubDeclarationOfName(
      CompilationUnit cu, @FullyQualifiedName String fqName) {
    // This loop finds the same top-level type as `declaredInStubFile` does.
    if (importContext(cu).pkgName() == null) {
      @Identifier String[] identifiers = identifiers(fqName);
      TypeDeclaration<?> topLevel = stubTopLevelType(cu, null, identifiers[0]);
      if (topLevel != null) {
        return stubMemberDeclaration(topLevel, identifiers);
      }
    }
    for (int dot = fqName.indexOf('.'); dot != -1; dot = fqName.indexOf('.', dot + 1)) {
      @Identifier String[] identifiers = identifiers(fqName.substring(dot + 1));
      TypeDeclaration<?> topLevel = stubTopLevelType(cu, fqName.substring(0, dot), identifiers[0]);
      if (topLevel != null) {
        return stubMemberDeclaration(topLevel, identifiers);
      }
    }
    return null;
  }

  /**
   * Returns the type declaration of the stub file that {@code identifiers} names, where {@code
   * topLevel} is the type that its first element names. Each later identifier names a member type
   * that the stub file declares, or that a type inherits from a supertype that the stub file
   * declares, as for {@link #memberBinaryName}.
   *
   * @param topLevel the type declaration that the first element of {@code identifiers} names
   * @param identifiers a type name that has been split at its {@code .} separators
   * @return the type declaration that {@code identifiers} names, or null if an identifier names no
   *     member type that the stub file declares
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable TypeDeclaration<?> stubMemberDeclaration(
      TypeDeclaration<?> topLevel, @Identifier String[] identifiers) {
    TypeDeclaration<?> declaration = topLevel;
    for (int i = 1; i < identifiers.length; i++) {
      TypeDeclaration<?> nestedType = memberTypeDeclaration(declaration, identifiers[i]);
      if (nestedType == null) {
        Object inherited = inheritedMemberType(declaration, identifiers[i]);
        if (inherited instanceof UndeterminedMemberType) {
          throw new UndeterminedNameException();
        } else if (!(inherited instanceof TypeDeclaration<?> inheritedDecl)) {
          // There is no such member type, or it is on the classpath.
          return null;
        } else {
          nestedType = inheritedDecl;
        }
      }
      declaration = nestedType;
    }
    return declaration;
  }

  /**
   * Returns the top-level type that the stub file declares, in package {@code pkg}, with the given
   * simple name. If {@code pkg} is non-null, the search considers {@code cu} first. The search
   * considers only {@code cu} for a type in the unnamed package, because no other compilation unit
   * can refer to a type in the unnamed package.
   *
   * @param cu the stub file's compilation unit in which the name is written, or null
   * @param pkg a package name, or null for the unnamed package
   * @param simpleName the simple name of a type
   * @return the top-level type of {@code pkg} named {@code simpleName}, or null if the stub file
   *     declares none
   */
  @SuppressWarnings("interning:not.interned") // reference equality of AST nodes
  private @Nullable TypeDeclaration<?> stubTopLevelType(
      @Nullable CompilationUnit cu,
      @Nullable @DotSeparatedIdentifiers String pkg,
      @Identifier String simpleName) {
    if (cu != null && Objects.equals(pkg, importContext(cu).pkgName())) {
      TypeDeclaration<?> result = topLevelType(cu, simpleName);
      if (result != null) {
        return result;
      }
    }
    if (pkg != null) {
      for (CompilationUnit unit : compilationUnitsByPackage.getOrDefault(pkg, List.of())) {
        if (unit != cu) {
          TypeDeclaration<?> result = topLevelType(unit, simpleName);
          if (result != null) {
            return result;
          }
        }
      }
    }
    return null;
  }

  /**
   * Returns the top-level type that the given compilation unit of the stub file declares with the
   * given simple name.
   *
   * @param cu a compilation unit of the stub file
   * @param simpleName the simple name of a type
   * @return the top-level type of {@code cu} named {@code simpleName}, or null if there is none
   */
  private @Nullable TypeDeclaration<?> topLevelType(
      CompilationUnit cu, @Identifier String simpleName) {
    return topLevelTypeCache
        .computeIfAbsent(
            cu,
            c -> {
              Map<@Identifier String, TypeDeclaration<?>> topLevelTypes = new HashMap<>();
              for (TypeDeclaration<?> topLevel : c.getTypes()) {
                @SuppressWarnings(
                    "signature") // https://tinyurl.com/cfissue/658 for getNameAsString
                @Identifier String name = topLevel.getNameAsString();
                topLevelTypes.putIfAbsent(name, topLevel);
              }
              return topLevelTypes;
            })
        .get(simpleName);
  }

  /**
   * Returns the declaration, in the stub file, that the first element of {@code identifiers} names
   * in the innermost scope, enclosing {@code node}, that declares it. The scopes searched are those
   * of the declarations that enclose {@code node} and of its compilation unit's top-level types.
   * Once the first identifier names a type, the caller resolves the remaining identifiers within
   * that type, without searching outer scopes.
   *
   * @param node a node in the stub file's AST
   * @param identifiers a type name that has been split at its {@code .} separators
   * @return the declaration of the first element of {@code identifiers}, as {@link
   *     #firstDeclarationAt} returns it, or null
   */
  private @Nullable Object enclosingDeclaration(Node node, @Identifier String[] identifiers) {
    Node child = null;
    for (Node n = node; n != null; child = n, n = n.getParentNode().orElse(null)) {
      // The scope of a member type is the body of the type that declares it (JLS 6.3), so a
      // member type is not in scope in its enclosing type's header: its annotations, type
      // parameters, supertypes, and record components.  The members of a type's body, including
      // its enum constants, are its BodyDeclaration children.
      boolean inBody = child == null || child instanceof BodyDeclaration;
      // The scope of a type parameter of a class, method, or constructor excludes the
      // declaration's modifiers (JLS 6.3), which include its annotations.
      boolean inModifiers = isModifierAnnotation(child, n);
      Object declaration = firstDeclarationAt(n, identifiers, !inModifiers, inBody);
      if (declaration != null || n instanceof CompilationUnit) {
        return declaration;
      }
    }
    return null;
  }

  /**
   * Returns true if {@code child} is one of the annotations among the modifiers of {@code n}.
   *
   * @param child a node in the stub file's AST, or null
   * @param n a node in the stub file's AST
   * @return true if {@code child} is an annotation among the modifiers of {@code n}
   */
  @SuppressWarnings("interning:not.interned") // reference equality of AST nodes
  private static boolean isModifierAnnotation(@Nullable Node child, Node n) {
    if (!(child instanceof AnnotationExpr) || !(n instanceof NodeWithAnnotations<?> annotated)) {
      return false;
    }
    // Compare by identity:  the question is whether `child` is one of the annotations, not whether
    // it is equal to one.
    for (AnnotationExpr anno : annotated.getAnnotations()) {
      if (anno == child) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the declaration, in the stub file, that the first element of {@code identifiers} names
   * among the types that {@code n} itself puts in scope: its type parameters, its declared and
   * inherited member types, or (for a compilation unit) its top-level types. A type parameter is
   * considered only if {@code identifiers} has one element, because a type parameter has no member
   * types.
   *
   * @param n a node in the stub file's AST
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param typeParamsInScope whether the type parameters of {@code n} are in scope; false if the
   *     name is written in the modifiers of {@code n}
   * @param memberTypesInScope whether the member types of {@code n}, if it is a type declaration,
   *     are in scope; false if the name is written in the header of {@code n} rather than its body
   * @return the declaration of the first element of {@code identifiers}: a {@link TypeParameter} of
   *     the stub file, a member type of {@code n} as {@link #memberType} returns it, a top-level
   *     type as {@link #topLevelType} returns it, or null
   */
  private @Nullable Object firstDeclarationAt(
      Node n,
      @Identifier String[] identifiers,
      boolean typeParamsInScope,
      boolean memberTypesInScope) {
    // Within one declaration, a type parameter and a declared member type cannot have the same
    // name.  A type parameter shadows an inherited member type of the same name, as in javac.
    if (typeParamsInScope
        && identifiers.length == 1
        && n instanceof NodeWithTypeParameters<?> nodeWithTypeParams) {
      for (TypeParameter typeParam : nodeWithTypeParams.getTypeParameters()) {
        if (typeParam.getNameAsString().equals(identifiers[0])) {
          return typeParam;
        }
      }
    }
    if (n instanceof TypeDeclaration<?> typeDecl) {
      if (!memberTypesInScope) {
        return null;
      }
      // The scope of a member type includes the body of every type that inherits it (JLS 6.3),
      // so search the inherited member types before leaving the body of `typeDecl`.
      return memberType(typeDecl, identifiers[0]);
    } else if (n instanceof CompilationUnit compilationUnit) {
      return topLevelType(compilationUnit, identifiers[0]);
    }
    return null;
  }

  /**
   * Returns the member type named {@code identifier} that {@code declaration} declares or inherits.
   * A member type that the stub file declares takes precedence. A stub file often omits some member
   * types of a type that is on the classpath, so a member type that the classpath class with the
   * same binary name declares comes next. A declared member type hides every inherited member type
   * of the same name (JLS 8.5), so inherited member types come last.
   *
   * @param declaration a type declaration in the stub file
   * @param identifier the simple name of a member type
   * @return the member type: a {@link TypeDeclaration} if the stub file declares it, a {@link
   *     Class} if it is on the classpath, an {@link UnloadableMemberType} if the classpath class
   *     with the same binary name as {@code declaration} declares it but it cannot be loaded, null
   *     if there is none, or {@link UndeterminedMemberType#INSTANCE} if it cannot be determined
   */
  private @Nullable Object memberType(
      TypeDeclaration<?> declaration, @Identifier String identifier) {
    TypeDeclaration<?> declared = memberTypeDeclaration(declaration, identifier);
    if (declared != null) {
      return declared;
    }
    try {
      // An undetermined result also ends the search, because the classpath class might declare a
      // member type named `identifier` that hides every inherited one.
      Object classpathDeclared = classpathDeclaredMemberType(declaration, identifier);
      if (classpathDeclared != null) {
        return classpathDeclared;
      }
    } catch (UnloadableMemberTypeException e) {
      // The member type hides every inherited member type and every type of the same name in an
      // enclosing scope, so the caller must not search them.
      @SuppressWarnings("signature") // a binary name, `$`, and an identifier
      @BinaryName String binaryName = qualifiedStubBinaryName(declaration) + "$" + identifier;
      return new UnloadableMemberType(binaryName);
    }
    return inheritedMemberType(declaration, identifier);
  }

  /**
   * A member type that the classpath class with the same binary name as a type declaration of the
   * stub file declares, but that cannot be loaded because a class that it depends on, such as its
   * superclass, is not on the classpath. Like every declared member type, it shadows the types of
   * the same name in enclosing scopes (JLS 6.4.1). {@link #classMemberType} also uses this record
   * for an unloadable member type that a class on the classpath declares. Its binary name is known,
   * but its member types are known only from class files; see {@link #unloadableMemberBinaryName}.
   *
   * <p>An unloadable member type that a type declaration of the stub file would inherit from a
   * supertype is not represented by this record. Without loading the member type, {@link
   * #inheritedMemberType} cannot determine its access modifiers, and so cannot determine whether it
   * is inherited. {@link #inheritedMemberType} therefore yields {@link
   * UndeterminedMemberType#INSTANCE}, so that the name is not resolved to a member type of another
   * supertype nor to a type in an enclosing scope.
   *
   * @param binaryName the binary name of the member type, such as {@code p.C$N}
   */
  private record UnloadableMemberType(@BinaryName String binaryName) {}

  /**
   * Returns the member type named {@code identifier} that {@code declaration} declares.
   *
   * @param declaration a type declaration in a stub file
   * @param identifier the simple name of a member type
   * @return the declaration of {@code identifier}, or null if there is none
   */
  private @Nullable TypeDeclaration<?> memberTypeDeclaration(
      TypeDeclaration<?> declaration, @Identifier String identifier) {
    return memberTypeDeclarationCache
        .computeIfAbsent(
            declaration,
            d -> {
              Map<@Identifier String, TypeDeclaration<?>> nestedTypes = new HashMap<>();
              for (BodyDeclaration<?> member : d.getMembers()) {
                if (member instanceof TypeDeclaration<?> nestedType) {
                  @SuppressWarnings(
                      "signature") // https://tinyurl.com/cfissue/658 for getNameAsString
                  @Identifier String name = nestedType.getNameAsString();
                  nestedTypes.putIfAbsent(name, nestedType);
                }
              }
              return nestedTypes;
            })
        .get(identifier);
  }

  /**
   * Returns the binary name, without its package, of the given type declaration of the stub file.
   * For example, if the stub file declares a top-level class {@code B} containing a nested class
   * {@code C}, then this method maps the declaration of {@code C} to {@code "B$C"}.
   *
   * @param declaration a type declaration in a stub file
   * @return the binary name of {@code declaration}, without its package
   */
  private static String stubBinaryName(TypeDeclaration<?> declaration) {
    TypeDeclaration<?> enclosing = enclosingTypeDeclaration(declaration);
    return enclosing == null
        ? declaration.getNameAsString()
        : stubBinaryName(enclosing) + "$" + declaration.getNameAsString();
  }

  /**
   * Returns the innermost type declaration of the stub file that strictly encloses the given type
   * declaration. For example, if the stub file declares a top-level class {@code B} containing a
   * nested class {@code C}, then this method maps the declaration of {@code C} to the declaration
   * of {@code B}, and the declaration of {@code B} to null.
   *
   * @param declaration a type declaration in a stub file
   * @return the innermost type declaration that strictly encloses {@code declaration}, or null if
   *     {@code declaration} is top-level
   */
  private static @Nullable TypeDeclaration<?> enclosingTypeDeclaration(
      TypeDeclaration<?> declaration) {
    for (Node n = declaration.getParentNode().orElse(null);
        n != null;
        n = n.getParentNode().orElse(null)) {
      if (n instanceof TypeDeclaration<?> typeDecl) {
        return typeDecl;
      }
    }
    return null;
  }

  /**
   * Returns the binary name of the class with the given name.
   *
   * @param className a type name as written in Java source, not necessarily fully qualified, such
   *     as {@code Entry}, {@code Map.Entry}, or {@code java.util.Map.Entry}
   * @param cu the stub file's compilation unit in which {@code className} is written, whose package
   *     and imports this method uses; or null for a detached node, to use the package and imports
   *     that the {@linkplain #ToIndexFileConverter(PackageDeclaration, List, AScene) public
   *     constructor} received and not to consider the types that the stub file declares
   * @param guess whether to guess a binary name when an identifier names no member type, as for
   *     {@link #classBinaryName(Node, Object, String, String[], boolean)}
   * @return binary name of class that {@code className} identifies in the current context, or null
   *     if resolution fails or if {@code guess} is false and the result would be a guess
   * @throws UndeterminedNameException if the type that {@code className} names, or whether it names
   *     one, cannot be determined
   */
  private @Nullable @BinaryName String resolve(
      @FullyQualifiedName String className, @Nullable CompilationUnit cu, boolean guess) {
    // A null compilation unit means a detached node, which is rare, so the cache omits it.
    if (cu == null) {
      return resolveUncachedOrThrow(className, null, guess);
    }
    Map<ResolveKey, Cached<@Nullable @BinaryName String>> cache =
        resolveCache.computeIfAbsent(cu, cu2 -> new HashMap<>());
    // A guessing call and a non-guessing call can have different results, so they do not share a
    // cache entry.
    ResolveKey key = new ResolveKey(className, guess);
    // Within a search for an inherited member type, reuse a cached result only if cyclic
    // inheritance would not cut a fresh resolution short at a type whose search is in progress.
    Cached<@Nullable @BinaryName String> cached = cache.get(key);
    if (cached != null && isReusable(cached)) {
      if (inheritanceVisited != null) {
        inheritanceVisited.add(cached.visited());
      }
      return cached.value();
    }
    // Cyclic inheritance can cut a search for an inherited member type short, so cache only a
    // result that no such search encloses and that no cut search affected, as inheritedMemberType
    // does.
    if (!inheritanceVisiting.isEmpty()) {
      return resolveUncachedOrThrow(className, cu, guess);
    }
    boolean outerSearchCut = inheritanceCycleCut;
    inheritanceCycleCut = false;
    Set<Visited> enclosingVisited = inheritanceVisited;
    Set<Visited> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    inheritanceVisited = visited;
    Visited node = null;
    try {
      // An undetermined result propagates as an exception, so the cache omits it.
      String result = resolveUncachedOrThrow(className, cu, guess);
      node = Visited.of(null, visited);
      if (!inheritanceCycleCut) {
        cache.put(key, new Cached<>(result, node));
      }
      return result;
    } finally {
      inheritanceCycleCut |= outerSearchCut;
      if (enclosingVisited != null) {
        enclosingVisited.add(node != null ? node : Visited.of(null, visited));
      }
      inheritanceVisited = enclosingVisited;
    }
  }

  /**
   * Returns true if {@code cached} is reusable now: {@link #inheritanceVisiting} contains none of
   * the type declarations whose inherited member types {@link #inheritedMemberType} sought while
   * computing {@code cached}. Otherwise, cyclic inheritance would cut a fresh computation short at
   * such a type declaration, and the fresh result could differ.
   *
   * @param cached a cached result
   * @return true if {@code cached} is reusable now
   */
  private boolean isReusable(Cached<?> cached) {
    if (inheritanceVisiting.isEmpty()) {
      return true;
    }
    return cached.visited().allDeclarations(visited -> !inheritanceVisiting.contains(visited));
  }

  /**
   * Returns true if {@code cycleCut} is reusable now: the type declarations whose search is in
   * progress, among those whose inherited member types {@link #inheritedMemberType} sought while
   * computing {@code cycleCut}, are exactly those whose search was in progress then. A fresh
   * computation would then be cut short at the same type declarations and would yield the same
   * result. Otherwise, as when a type declaration whose search was in progress then is no longer, a
   * fresh computation could search farther and yield a different result.
   *
   * @param cycleCut a result that cyclic inheritance cut short
   * @return true if {@code cycleCut} is reusable now
   */
  private boolean isReusable(CycleCutResult cycleCut) {
    // Neither list has duplicates, so the two sets are equal if they have the same size and every
    // element of `inProgress` is in progress.
    List<TypeDeclaration<?>> visitedInProgress =
        cycleCut.cached().visited().declarationsIn(inheritanceVisiting);
    if (visitedInProgress.size() != cycleCut.inProgress().size()) {
      return false;
    }
    for (TypeDeclaration<?> inProgress : cycleCut.inProgress()) {
      if (!inheritanceVisiting.contains(inProgress)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns the binary name of the class with the given name, without consulting the cache.
   *
   * @param className a type name as written in Java source, not necessarily fully qualified, such
   *     as {@code Entry}, {@code Map.Entry}, or {@code java.util.Map.Entry}
   * @param cu the stub file's compilation unit in which {@code className} is written, whose package
   *     and imports this method uses; or null for a detached node, to use the package and imports
   *     that the {@linkplain #ToIndexFileConverter(PackageDeclaration, List, AScene) public
   *     constructor} received and not to consider the types that the stub file declares
   * @param guess whether to guess a binary name when an identifier names no member type, as for
   *     {@link #resolve}
   * @return binary name of class that {@code className} identifies in the current context, or null
   *     if resolution fails or if {@code guess} is false and the result would be a guess
   * @throws UndeterminedNameException if the type that {@code className} names, or whether it names
   *     one, cannot be determined, such as because the class file of a class that the name might
   *     denote cannot be read
   */
  private @Nullable @BinaryName String resolveUncachedOrThrow(
      @FullyQualifiedName String className, @Nullable CompilationUnit cu, boolean guess) {
    try {
      return resolveInContext(className, cu, guess);
    } catch (ClassFormatError e) {
      // A class that the name might denote exists, but its class file cannot be read, such as
      // because its version is too new for this JVM.  The name might denote that class, so a later
      // scope or import must not supply the name.  Do not abort the conversion either.
      throw new UndeterminedNameException();
    } catch (GuessedNameException e) {
      // `guess` is false, and the name denotes no type other than the one whose binary name would
      // be a guess, so a later scope or import must not supply the name.
      return null;
    }
  }

  /**
   * Thrown, when a caller has disabled guessing, where name resolution would otherwise guess a
   * binary name because an identifier names no member type of a type that the stub file declares.
   * The type that the name denotes, if any, is that member type, so resolution does not continue
   * with other scopes or imports, which could yield a type that the name does not denote.
   */
  private static final class GuessedNameException extends RuntimeException {
    /** Unique identifier for serialization. */
    private static final long serialVersionUID = 20261224L;

    /** Creates a GuessedNameException, which has no message, cause, or stack trace. */
    GuessedNameException() {
      super(null, null, false, false);
    }
  }

  /**
   * Returns the binary name of the class with the given name, without consulting the cache, as
   * {@link #resolveUncachedOrThrow} does.
   *
   * @param className a type name as written in Java source, not necessarily fully qualified
   * @param cu the stub file's compilation unit in which {@code className} is written, or null for a
   *     detached node, as for {@link #resolveUncachedOrThrow}
   * @param guess whether to guess a binary name when an identifier names no member type, as for
   *     {@link #resolve}
   * @return binary name of class that {@code className} identifies in the current context, or null
   *     if resolution fails
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   * @throws ClassFormatError if the class file of a class that {@code className} might denote
   *     cannot be read
   * @throws GuessedNameException if {@code guess} is false and the result would be a guess
   */
  private @Nullable @BinaryName String resolveInContext(
      @FullyQualifiedName String className, @Nullable CompilationUnit cu, boolean guess) {
    // The package applies only within the compilation unit that declares it (JLS 7.4).  In Java,
    // an import also applies only within the compilation unit that contains it (JLS 7.5).  In a
    // stub file, however, the stub parser gives every compilation unit all of the stub file's
    // imports, so an import applies throughout the stub file.
    ImportContext context = importContext(cu);
    String cuPkgName = context.pkgName();

    // The order of the lookups below is the order in which Java resolves a type name: a
    // single-type import shadows a type in the current package, which shadows a type that an
    // import-on-demand declaration makes available.

    for (String declName : context.singleTypeImports()) {
      String qualifiedName = mergeImport(declName, className);
      if (qualifiedName != null) {
        String binaryName = classBinaryName(qualifiedName, cu, guess);
        if (binaryName != null) {
          return binaryName;
        }
      }
    }
    if (cuPkgName != null) {
      // The first identifier of `className` names a type in the current package, not a
      // subpackage, so every later identifier names a member type.  Therefore, search only the
      // stub file's declarations in the current package itself.
      String declared = (cu == null) ? null : declaredInPackage(cu, cuPkgName, className, guess);
      if (declared != null) {
        return declared;
      }
      // Interpret the later identifiers as member types only if the first identifier names a
      // top-level type of the current package.  Otherwise, a name such as `p.Foo` could denote a
      // top-level class `p$Foo` whose name contains `$`.
      @Identifier String[] identifiers = identifiers(className);
      @SuppressWarnings("signature") // a top-level type in a package
      @ClassGetName String firstName = cuPkgName + "." + identifiers[0];
      Class<?> first = loadClass(firstName);
      if (first != null) {
        // Look up each later identifier as a member type, rather than loading the binary name
        // that replaces each `.` by `$`:  a class file with that name could be that of an
        // unrelated class, such as a top-level class whose name contains `$`, and a member type
        // that is declared but cannot be loaded is still the type that the name denotes.  If which
        // type the name denotes cannot be determined, then `classMemberBinaryName` throws
        // UndeterminedNameException, so that an import on demand does not supply the name.
        String binaryName = classMemberBinaryName(first, identifiers, 1, false);
        if (binaryName != null) {
          return binaryName;
        }
      }
    }

    for (String prefix : context.onDemandImports()) {
      String binaryName = onDemandImportBinaryName(prefix, className, cu);
      if (binaryName != null) {
        return binaryName;
      }
    }

    {
      // Every Java program implicitly does "import java.lang.*",
      // so see whether this class is in that package.
      String binaryName = onDemandImportBinaryName("java.lang", className, cu);
      if (binaryName != null) {
        return binaryName;
      }
    }

    // No import on demand makes available a type with the resulting name.  Use a guess that an
    // import on demand of a stub-declared type yields, so that a reference to a type that only the
    // stub file names is still converted.  A caller that does not guess gets no result:  the name
    // denotes a member type of the stub-declared type, if anything, so no later lookup may supply
    // it.
    String accessibleGuess = onDemandImportGuess(context.onDemandImports(), className, cu, true);
    if (accessibleGuess != null) {
      if (!guess) {
        throw new GuessedNameException();
      }
      return accessibleGuess;
    }

    String binaryName = classBinaryName(className, cu, guess);
    if (binaryName != null) {
      return binaryName;
    }

    // An import on demand does not make an inaccessible type available, so such a type does not
    // shadow the package that the first identifier of a qualified name names (JLS 6.5.2).  Use a
    // guess from an inaccessible stub-declared type only if the name is not a fully qualified one.
    return guess ? onDemandImportGuess(context.onDemandImports(), className, cu, false) : null;
  }

  /**
   * Returns the binary name of the class that {@code className} names via the import on demand
   * {@code prefix.*}.
   *
   * <p>An import on demand makes available the top-level types of a package or the member types
   * that a type declares, but not the subpackages of the package, nor the member types of those
   * types, nor the member types that the type inherits. (javac does not make an inherited member
   * type available via an import on demand, although a static import on demand makes it available.)
   * Therefore, the first identifier of {@code className} names a top-level type of package {@code
   * prefix} or a member type that type {@code prefix} declares. Each later identifier names a
   * member type, declared or inherited, of the type that the preceding identifiers name. For
   * example, via {@code import java.util.*;}, {@code AbstractMap.Entry} names {@code
   * java.util.Map$Entry}.
   *
   * <p>A type that the stub file declares takes precedence over the class on the classpath with the
   * same binary name. If the stub declaration is inaccessible, then the import does not make that
   * class available either.
   *
   * @param prefix a package or type name that an import on demand imports from, such as {@code
   *     java.util} for {@code import java.util.*;} or {@code java.util.Map} for {@code import
   *     java.util.Map.*;}
   * @param className a class name
   * @param cu the stub file's compilation unit, or null not to consider the types that the stub
   *     file declares
   * @return the binary name of the class that {@code className} names via the import, or null if
   *     the import on demand {@code prefix.*} does not make available a type that the first
   *     identifier of {@code className} names, or if no type has the name that results
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable @BinaryName String onDemandImportBinaryName(
      @FullyQualifiedName String prefix,
      @FullyQualifiedName String className,
      @Nullable CompilationUnit cu) {
    // A binary name that the stub file yields but that neither the stub file nor the classpath
    // declares is a guess, such as `p.B$Missing` for `B.Missing` where the stub file declares `B`
    // without `Missing`.  This method does not return a guess; see `onDemandImportGuess`.
    @Identifier String[] identifiers = identifiers(className);
    if (cu != null) {
      OnDemandStubType stubType = onDemandImportStubType(prefix, identifiers, cu);
      if (stubType != null) {
        if (!stubType.accessible()) {
          // The stub declaration takes precedence over the classpath, so the import does not make
          // available the classpath class with the same binary name, even if that is accessible.
          return null;
        }
        // A guess could be the binary name of an unrelated class, such as a top-level class whose
        // name contains `$`, so do not guess.  Without guessing, a result names a stub-declared
        // type, a class that loads, or a member type that a class file declares.  Do not check
        // whether the result loads:  a member type that is declared but cannot be loaded is still
        // the type that the name denotes, so a later import must not supply it.
        String declared = memberBinaryName(stubType.first(), identifiers, 1, false);
        if (declared != null) {
          return declared;
        }
      }
    }
    return onDemandImportClasspathBinaryName(prefix, identifiers, cu);
  }

  /**
   * Returns a guess at the binary name of the class that {@code className} names via an import on
   * demand, for use when no import on demand makes available a type that has the resulting name. If
   * {@code accessible} is true, the guess is the binary name that the first import on demand
   * (including the implicit {@code import java.lang.*;}) that makes available a stub-declared type
   * that the first identifier of {@code className} names yields, even though neither the stub file
   * nor the classpath declares a type with that name. For example, for {@code B.Missing} where the
   * stub file declares {@code p.B} without {@code Missing}, the guess is {@code p.B$Missing}.
   *
   * <p>If {@code accessible} is false, then the guess instead comes from the first import on demand
   * whose inaccessible stub-declared type the first identifier of {@code className} names. For
   * example, for {@code SimpleEntry} via {@code import java.util.AbstractMap.*;} where the stub
   * file declares {@code SimpleEntry} as a private member type of {@code java.util.AbstractMap},
   * the guess is {@code java.util.AbstractMap$SimpleEntry}. An inaccessible type does not shadow a
   * type that a later import on demand makes available (JLS 7.5.2), nor a package, so the caller
   * uses such a guess only if no accessible stub-declared type yields a guess and the name is not a
   * fully qualified one.
   *
   * <p>A partial stub declaration can omit a member type or a supertype, so a type that a later
   * import on demand makes available takes precedence over a guess; therefore, the caller uses the
   * guess only after checking every import on demand.
   *
   * @param onDemandImports the prefixes of the imports on demand, such as {@code java.util} for
   *     {@code import java.util.*;}, not including {@code java.lang}
   * @param className a class name
   * @param cu the stub file's compilation unit, or null not to consider the types that the stub
   *     file declares
   * @param accessible true to use only a stub-declared type that the import makes available, false
   *     to use only one that is inaccessible to the import
   * @return a guess at the binary name of the class that {@code className} names via an import on
   *     demand, or null if there is none
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable @BinaryName String onDemandImportGuess(
      List<@FullyQualifiedName String> onDemandImports,
      @FullyQualifiedName String className,
      @Nullable CompilationUnit cu,
      boolean accessible) {
    if (cu == null) {
      return null;
    }
    @Identifier String[] identifiers = identifiers(className);
    List<@FullyQualifiedName String> prefixes = new ArrayList<>(onDemandImports.size() + 1);
    prefixes.addAll(onDemandImports);
    prefixes.add("java.lang");
    for (String prefix : prefixes) {
      OnDemandStubType stubType = onDemandImportStubType(prefix, identifiers, cu);
      if (stubType != null && stubType.accessible() == accessible) {
        return memberBinaryName(stubType.first(), identifiers, 1);
      }
    }
    return null;
  }

  /**
   * Returns the binary name of the class on the classpath that {@code identifiers} names via the
   * import on demand {@code prefix.*}, as described in {@link #onDemandImportBinaryName}.
   *
   * @param prefix a package or type name that an import on demand imports from, such as {@code
   *     java.util} for {@code import java.util.*;} or {@code java.util.Map} for {@code import
   *     java.util.Map.*;}
   * @param identifiers a class name that has been split at its {@code .} separators
   * @param cu the stub file's compilation unit, or null for a detached node
   * @return the binary name of the class on the classpath that {@code identifiers} names via the
   *     import, or null if there is none
   * @throws UndeterminedNameException if the import makes available the type that the first element
   *     of {@code identifiers} names, but whether a later identifier names a member type cannot be
   *     determined
   */
  private @Nullable @BinaryName String onDemandImportClasspathBinaryName(
      @FullyQualifiedName String prefix,
      @Identifier String[] identifiers,
      @Nullable CompilationUnit cu) {
    // Only the first identifier is appended to `prefix`.  If the whole class name were, then a
    // name such as `A.B` could resolve to a class `B` of a subpackage `prefix.A`, which the import
    // does not make available, instead of a member type of the type `prefix.A`.
    String firstBinaryName = loadClassBinaryName(prefix + "." + identifiers[0]);
    Class<?> first = firstBinaryName == null ? null : loadClass(firstBinaryName);
    if (first == null) {
      if (declaresUnloadableMemberType(prefix, identifiers[0])) {
        // The name denotes a member type that type `prefix` declares but that cannot be loaded, so
        // whether the import makes it available, and its member types, cannot be determined.  A
        // later import must not supply the name.
        throw new UndeterminedNameException();
      }
      return null;
    }
    @DotSeparatedIdentifiers String importPackage = importPackage(cu);
    try {
      if (first.getDeclaringClass() == null) {
        // `loadClassBinaryName` reads some `.` separators of `prefix` as `$`, so `first` might be
        // a top-level class whose name contains `$`, such as `java$util$Foo` for `java.util.Foo`.
        // A top-level type is available via the import only if `prefix` names its package.
        if (!first.getPackageName().equals(prefix)) {
          return null;
        }
      } else if (!first.getSimpleName().equals(identifiers[0])) {
        // `first` is a member type, so `prefix` must name the type that declares it.  The first
        // identifier, such as `Map$Entry` via `import java.util.*;`, might instead be the binary
        // name of a member type, without its package, which the import does not make available.
        return null;
      }
      // An import on demand makes available only the accessible top-level or member types (JLS
      // 7.5.2).  An inaccessible one does not shadow a type that a later import on demand makes
      // available.
      if (!isClassImportAccessible(first, importPackage)) {
        return null;
      }
    } catch (NoClassDefFoundError | IncompatibleClassChangeError | SecurityException e) {
      // The class that declares `first` cannot be loaded, or the class loader refuses it, so the
      // converter cannot determine whether the import makes `first` available.  Treat `first` as
      // unavailable.
      return null;
    }
    // If the import makes `first` available, so that the name denotes a member type of `first`, but
    // which one cannot be determined, then `classMemberBinaryName` throws
    // UndeterminedNameException:  a later import must not supply the name.  A name whose later
    // identifier names no member type yields null, so that a later import can supply the name.  A
    // guess could be the binary name of an unrelated class, such as a top-level class whose name
    // contains `$`, so do not guess.  Without guessing, a result names a class that loads or a
    // member type that a class file declares.  Do not check whether the result loads:  a member
    // type that is declared but cannot be loaded, such as because its superclass is not on the
    // classpath, is still the type that the name denotes, so a later import must not supply it.
    return classMemberBinaryName(first, identifiers, 1, false);
  }

  /**
   * Returns true if the class on the classpath that a fully qualified name refers to declares a
   * member type named {@code identifier}, according to its class file, or if that cannot be
   * determined. A caller uses this method after the member type fails to load, to tell a member
   * type that exists but cannot be loaded, such as because its superclass is not on the classpath,
   * from an absent one.
   *
   * @param ownerName a fully qualified name, such as {@code p.Owner}
   * @param identifier the simple name of a member type
   * @return true if the class that {@code ownerName} refers to declares a member type named {@code
   *     identifier} or if that cannot be determined; false if no class has the name or the class
   *     declares no such member type
   * @throws ClassFormatError if the class file of a class that {@code ownerName} might refer to
   *     cannot be read
   */
  private static boolean declaresUnloadableMemberType(
      String ownerName, @Identifier String identifier) {
    String ownerBinaryName = loadClassBinaryName(ownerName);
    Class<?> owner = ownerBinaryName == null ? null : loadClass(ownerBinaryName);
    if (owner == null) {
      return false;
    }
    try {
      return declaresMemberTypeNamed(owner, identifier);
    } catch (LinkageError | SecurityException e) {
      // Whether `owner` declares the member type cannot be determined.
      return true;
    }
  }

  /**
   * A type that the stub file declares and that the first identifier of a class name names via an
   * import on demand, whether or not the import makes the type available. For example, for {@code
   * SimpleEntry} via {@code import java.util.AbstractMap.*;}, it is the stub declaration of {@code
   * java.util.AbstractMap.SimpleEntry}, if the stub file declares that type.
   *
   * <p>{@link #memberBinaryName} yields the binary name of the type that the whole class name
   * names. This record does not hold that binary name, because computing it can throw {@link
   * UndeterminedNameException}, and an inaccessible type does not determine the type that the class
   * name names.
   *
   * @param first the stub-declared type that the first identifier of the class name names
   * @param accessible true if {@code first} is accessible to the import, so that the import makes
   *     {@code first} available (JLS 7.5.2)
   */
  private record OnDemandStubType(TypeDeclaration<?> first, boolean accessible) {}

  /**
   * If the first element of {@code identifiers} names, via the import on demand {@code prefix.*}, a
   * top-level type of a package that the stub file declares, or a member type that a type of the
   * stub file declares in the stub file, returns that type, whether or not the import makes it
   * available. Otherwise returns null. The import does not make available a member type that the
   * type inherits (JLS 7.5.2).
   *
   * @param prefix a package or type name that an import on demand imports from, such as {@code
   *     java.util} for {@code import java.util.*;} or {@code java.util.Map} for {@code import
   *     java.util.Map.*;}
   * @param identifiers a class name that has been split at its {@code .} separators
   * @param cu the stub file's compilation unit in which the import is written
   * @return the type that the first element of {@code identifiers} names via the import, or null if
   *     it names no type that the stub file declares in {@code prefix}
   * @throws UndeterminedNameException if whether an identifier of {@code prefix} names a member
   *     type cannot be determined
   */
  private @Nullable OnDemandStubType onDemandImportStubType(
      @FullyQualifiedName String prefix, @Identifier String[] identifiers, CompilationUnit cu) {
    // A package cannot have a subpackage and a top-level type of the same name (JLS 7.1), so a
    // stub file that describes real code declares at most one of the two types that the lookups
    // below find.  If an erroneous stub file declares both, then this method uses the top-level
    // type, even if it is inaccessible.
    @SuppressWarnings("signature") // if `prefix` names a type, then no package has its name
    @DotSeparatedIdentifiers String prefixAsPackage = prefix;
    TypeDeclaration<?> first = stubTopLevelType(cu, prefixAsPackage, identifiers[0]);
    if (first == null) {
      // Walk the stub declarations that `prefix` names, rather than reading back the binary name
      // that `declaredInStubFile` yields.  That binary name might be a guess, which might be the
      // name of an unrelated top-level type whose name contains `$`.
      TypeDeclaration<?> prefixDecl = stubDeclarationOfName(cu, prefix);
      first = prefixDecl == null ? null : memberTypeDeclaration(prefixDecl, identifiers[0]);
    }
    if (first == null) {
      return null;
    }
    return new OnDemandStubType(first, isImportAccessible(first, cu));
  }

  /**
   * Returns the package of {@code cu}. A package-private or protected type is accessible to an
   * import on demand in {@code cu} only if the type is declared in that package (JLS 6.6.1).
   *
   * @param cu a compilation unit of the stub file, or null for a detached node
   * @return the package of {@code cu}; the unnamed package is {@code ""}
   */
  @SuppressWarnings("signature") // Class.getPackageName() also returns "" for the unnamed package
  private @DotSeparatedIdentifiers String importPackage(@Nullable CompilationUnit cu) {
    String cuPkgName = importContext(cu).pkgName();
    return cuPkgName == null ? "" : cuPkgName;
  }

  /**
   * Returns true if the given top-level or member type is accessible to an import on demand in the
   * given compilation unit, as javac determines it: a public type, or a member type of an interface
   * or annotation interface, is accessible; a private member type is not; a protected or
   * package-private type is accessible only in its own package.
   *
   * <p>A stub file can omit the access modifier of a type. The accessibility of such a type is that
   * of the class on the classpath that has the same binary name, if there is one. Otherwise, this
   * method treats the type as public.
   *
   * @param memberDecl a top-level or member type of the stub file
   * @param cu a compilation unit of the stub file, in which the import is written
   * @return true if {@code memberDecl} is accessible to an import in {@code cu}
   */
  private boolean isImportAccessible(TypeDeclaration<?> memberDecl, CompilationUnit cu) {
    Node parent = memberDecl.getParentNode().orElse(null);
    if ((parent instanceof ClassOrInterfaceDeclaration classDecl && classDecl.isInterface())
        || parent instanceof AnnotationDeclaration
        || memberDecl.isPublic()) {
      return true;
    }
    if (memberDecl.isPrivate()) {
      return false;
    }
    if (!memberDecl.isProtected()) {
      // `classpathClass` returns a class only if its declaring class can be loaded, so
      // `isClassImportAccessible` does not throw.
      Class<?> classpathType = classpathClass(memberDecl);
      return classpathType == null || isClassImportAccessible(classpathType, importPackage(cu));
    }
    return stubPackage(memberDecl).equals(importPackage(cu));
  }

  /**
   * Returns true if the given top-level or member type on the classpath is accessible to an import
   * in the given package: a public type, or a member type of an interface or annotation interface,
   * is accessible; a private member type is not; a protected or package-private type is accessible
   * only in its own package.
   *
   * @param clazz a top-level or member type on the classpath
   * @param importPackage the package in which the import is written; the unnamed package is {@code
   *     ""}
   * @return true if {@code clazz} is accessible to an import in {@code importPackage}
   * @throws NoClassDefFoundError if the class that declares {@code clazz} is not on the classpath
   * @throws IncompatibleClassChangeError if the class files of {@code clazz} and of the class that
   *     declares it disagree about whether {@code clazz} is a member type
   * @throws SecurityException if the class loader refuses to load the class that declares {@code
   *     clazz}
   */
  private static boolean isClassImportAccessible(
      Class<?> clazz, @DotSeparatedIdentifiers String importPackage) {
    Class<?> declaringClass = clazz.getDeclaringClass();
    int modifiers = clazz.getModifiers();
    if ((declaringClass != null && declaringClass.isInterface())
        || java.lang.reflect.Modifier.isPublic(modifiers)) {
      return true;
    }
    if (java.lang.reflect.Modifier.isPrivate(modifiers)) {
      return false;
    }
    return clazz.getPackageName().equals(importPackage);
  }

  /**
   * Returns the class on the classpath with the same binary name as the given type declaration of
   * the stub file, and that is declared as the type declaration is: a top-level class if the type
   * declaration is top-level, and otherwise a member type of the classpath counterpart, as this
   * method defines it, of the type declaration's enclosing type. An unrelated class can have the
   * same binary name, such as a top-level class {@code p.Base$N} for a member type {@code N} of
   * {@code p.Base}.
   *
   * @param declaration a type declaration in the stub file
   * @return the class on the classpath with the same binary name as {@code declaration}, or null if
   *     there is none, it is declared differently, it or the class that declares it cannot be
   *     loaded or read, or the class loader refuses to load it
   */
  private @Nullable Class<?> classpathClass(TypeDeclaration<?> declaration) {
    if (classpathClassCache.containsKey(declaration)) {
      return classpathClassCache.get(declaration);
    }
    Class<?> clazz;
    try {
      // Do not call `loadClass`, which returns null for a class that exists but cannot be linked,
      // as for a class that is not on the classpath.
      clazz =
          Class.forName(
              qualifiedStubBinaryName(declaration),
              false,
              ToIndexFileConverter.class.getClassLoader());
      if (!isDeclaredAs(clazz, declaration)) {
        clazz = null;
      }
    } catch (ClassNotFoundException e) {
      // No class has the binary name of `declaration`.
      clazz = null;
    } catch (LinkageError | SecurityException e) {
      // The class exists, but it cannot be loaded, or whether it is declared as `declaration` is
      // cannot be determined, so `declaration` has no usable counterpart on the classpath.  The
      // class might nonetheless declare member types that the stub file omits.  A ClassFormatError,
      // such as an UnsupportedClassVersionError, means that a class file cannot be read.  A
      // NoClassDefFoundError means that a class that the class depends on, such as its superclass
      // or its declaring class, is not on the classpath.  A ClassCircularityError means that the
      // class is its own superclass or superinterface.  A SecurityException means that the class
      // loader refuses to load the class or its declaring class.
      clazz = null;
      if (!isDeclaredOtherwise(declaration)) {
        unreadableClasspathClasses.add(declaration);
      }
    }
    classpathClassCache.put(declaration, clazz);
    return clazz;
  }

  /**
   * Returns true if {@code clazz} is declared as {@code declaration} is: as a top-level class if
   * {@code declaration} is top-level, and otherwise as a member type of the {@linkplain
   * #classpathClass classpath counterpart} of the enclosing type of {@code declaration}.
   *
   * @param clazz a class on the classpath, with the same binary name as {@code declaration}
   * @param declaration a type declaration in the stub file
   * @return true if {@code clazz} is declared as {@code declaration} is, false if not
   * @throws LinkageError if the class that declares or encloses {@code clazz} cannot be loaded or
   *     read, or if the class files of {@code clazz} and of that class disagree about whether
   *     {@code clazz} is a member type, so that how {@code clazz} is declared cannot be determined
   * @throws SecurityException if the class loader refuses to load the class that declares {@code
   *     clazz}, such as because its signer differs from that of another class in its package
   */
  private boolean isDeclaredAs(Class<?> clazz, TypeDeclaration<?> declaration) {
    TypeDeclaration<?> enclosing = enclosingTypeDeclaration(declaration);
    Class<?> declaringClass = clazz.getDeclaringClass();
    if (enclosing == null) {
      // A local or anonymous class, such as `p.Host$1Local`, has no declaring class either, but it
      // has an enclosing class, so it is not top-level.
      return declaringClass == null && clazz.getEnclosingClass() == null;
    }
    String simpleName = clazz.getSimpleName();
    // The binary name of a member type is that of its declaring class, `$`, and its simple name
    // (JLS 13.1), so javac gives `clazz`, which has the binary name of `declaration`, the simple
    // name of `declaration` if it is a member type of the counterpart of `enclosing`.  A class
    // file that was edited or rewritten might not, though.
    return declaringClass != null
        && simpleName.equals(declaration.getNameAsString())
        && declaringClass == classpathClass(enclosing);
  }

  /**
   * Returns true if the class file with the binary name of {@code declaration}, which cannot be
   * loaded, shows that its class is not declared as {@code declaration} is, as {@link
   * #isDeclaredAs} determines for a class that can be loaded. The InnerClasses attribute of a class
   * file can be read even if the class cannot be loaded, such as because its version is too new for
   * this JVM. For example, a class file {@code p/Owner$N.class} whose InnerClasses attribute shows
   * that it is the member type {@code N} of {@code p.Owner} is not the class file of a top-level
   * stub type {@code p.Owner$N}.
   *
   * @param declaration a type declaration in the stub file
   * @return true if the class file with the binary name of {@code declaration} shows that it is
   *     declared differently; false if it shows that it is declared alike, or if its declaration
   *     cannot be determined, such as because the class file cannot be read
   */
  private boolean isDeclaredOtherwise(TypeDeclaration<?> declaration) {
    InnerClassesAttribute attribute =
        readInnerClassesAttribute(qualifiedStubBinaryName(declaration));
    if (attribute == null) {
      return false;
    }
    String declaringClass = attribute.declaringClass();
    TypeDeclaration<?> enclosing = enclosingTypeDeclaration(declaration);
    if (enclosing == null) {
      // Whether a class file that is not that of a member type is that of a top-level class or of
      // a local or anonymous class cannot be determined from its InnerClasses attribute.
      return declaringClass != null;
    }
    // The class file of a member type has an InnerClasses entry for itself that names its
    // declaring class and its simple name (JVMS 4.7.6).
    return declaringClass == null
        || !declaringClass.equals(qualifiedStubBinaryName(enclosing))
        || !declaration.getNameAsString().equals(attribute.simpleName());
  }

  /**
   * Returns the binary name of the class that the given fully qualified name refers to: the class
   * that the stub file declares, if the stub file declares it, and otherwise a class on the
   * classpath.
   *
   * @param fqName a fully qualified class name
   * @param cu the stub file's compilation unit, or null not to consider the types that the stub
   *     file declares
   * @param guess whether to guess a binary name when an identifier names no member type of a type
   *     that the stub file declares
   * @return the binary name of the class that {@code fqName} refers to, or null
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   * @throws GuessedNameException if {@code guess} is false and an identifier names no member type
   *     of a type that the stub file declares
   */
  private @Nullable @BinaryName String classBinaryName(
      @FullyQualifiedName String fqName, @Nullable CompilationUnit cu, boolean guess) {
    if (cu != null) {
      String declared = declaredInStubFile(cu, fqName, guess);
      if (declared != null) {
        return declared;
      }
    }
    return loadClassBinaryName(fqName);
  }

  /**
   * Returns the binary name of the type that {@code identifiers} names, where {@code declaration}
   * is the type that the elements of {@code identifiers} before index {@code start} name. Each
   * remaining identifier names a member type, declared or inherited, as for {@link #memberType}. If
   * an identifier names no member type of the type that the preceding identifiers name, the result
   * is that type's binary name followed by the identifier and the ones after it, each preceded by
   * {@code $}. For example, if the stub file declares a class {@code B} in package {@code p}, and
   * {@code B} has no member type {@code Missing}, then the result for {@code B.Missing.X} is {@code
   * p.B$Missing$X}.
   *
   * @param declaration a type declaration in the stub file
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of {@code
   *     declaration}
   * @return the binary name of the type that {@code identifiers} names
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @BinaryName String memberBinaryName(
      TypeDeclaration<?> declaration, @Identifier String[] identifiers, int start) {
    String result = memberBinaryName(declaration, identifiers, start, true);
    assert result != null : "@AssumeAssertion(nullness): with guessing, the result is non-null";
    return result;
  }

  /**
   * Returns the binary name of the type that {@code identifiers} names, as {@link
   * #memberBinaryName(TypeDeclaration, String[], int)} does. If {@code guess} is false, the result
   * is instead null wherever that method would guess a binary name because an identifier names no
   * member type. Such a guess could be the binary name of an unrelated class, such as a top-level
   * class whose name contains {@code $}, so a caller that checks whether a class with the resulting
   * name exists must not guess.
   *
   * @param declaration a type declaration in the stub file
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of {@code
   *     declaration}
   * @param guess whether to guess a binary name when an identifier names no member type
   * @return the binary name of the type that {@code identifiers} names, or null if {@code guess} is
   *     false and an identifier names no member type
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable @BinaryName String memberBinaryName(
      TypeDeclaration<?> declaration, @Identifier String[] identifiers, int start, boolean guess) {
    if (start == identifiers.length) {
      return qualifiedStubBinaryName(declaration);
    }
    Object nestedType = memberType(declaration, identifiers[start]);
    if (nestedType instanceof TypeDeclaration<?> nestedDecl) {
      return memberBinaryName(nestedDecl, identifiers, start + 1, guess);
    } else if (nestedType instanceof Class<?> nestedClass) {
      return classMemberBinaryName(nestedClass, identifiers, start + 1, guess);
    } else if (nestedType instanceof UnloadableMemberType unloadable) {
      String result = unloadableMemberBinaryName(unloadable.binaryName(), identifiers, start + 1);
      if (result == null) {
        throw new UndeterminedNameException();
      }
      return result;
    } else if (nestedType instanceof UndeterminedMemberType) {
      throw new UndeterminedNameException();
    }
    // `memberType` returned null.
    return guess
        ? memberBinaryNameGuess(qualifiedStubBinaryName(declaration), identifiers, start)
        : null;
  }

  /**
   * Thrown when the converter cannot determine which type a name denotes, because a search for a
   * member type reaches a class that cannot be read. A method that resolves a name catches it and
   * treats the name as unresolved. The method does not continue with other scopes or imports, which
   * could yield a type that the name does not denote, nor does it guess a binary name, which could
   * be the name of an unrelated top-level class whose name contains {@code $}.
   */
  private static final class UndeterminedNameException extends RuntimeException {
    /** Unique identifier for serialization. */
    private static final long serialVersionUID = 20261208L;

    /** Creates an UndeterminedNameException, which has no message, cause, or stack trace. */
    UndeterminedNameException() {
      super(null, null, false, false);
    }
  }

  /**
   * Returns {@code binaryName} followed by the elements of {@code identifiers} from index {@code
   * start} on, each preceded by {@code $}. For example, the result for {@code p.B}, the identifiers
   * {@code B}, {@code Missing}, and {@code X}, and index 1 is {@code p.B$Missing$X}. The result is
   * a guess at the binary name of the type that the identifiers name, after an identifier for which
   * no member type is known.
   *
   * @param binaryName the binary name of a class that is not an array, such as {@code p.B}
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} to append
   * @return {@code binaryName} followed by the elements of {@code identifiers} from index {@code
   *     start} on, each preceded by {@code $}
   */
  @SuppressWarnings("signature") // a binary name, followed by identifiers that each follow a `$`
  private static @BinaryName String memberBinaryNameGuess(
      String binaryName, @Identifier String[] identifiers, int start) {
    return binaryName
        + "$"
        + String.join("$", Arrays.copyOfRange(identifiers, start, identifiers.length));
  }

  /**
   * Returns the binary name of the type that {@code identifiers} names, where the elements of
   * {@code identifiers} before index {@code start} name a member type that cannot be loaded, whose
   * binary name is {@code binaryName}. Each remaining identifier must name a member type that the
   * type that the preceding identifiers name declares, according to the InnerClasses attribute of
   * its class file, which can be read even if the class cannot be loaded. Otherwise, the type that
   * the identifier names, if any, cannot be determined: it might be a member type that is inherited
   * from a supertype that cannot be loaded. A guess could be the binary name of an unrelated class,
   * such as a top-level class whose name contains {@code $}.
   *
   * <p>A class file with a member type's binary name need not be that of the member type: it could
   * be that of an unrelated class, such as a top-level class whose name contains {@code $}. If a
   * class file with that binary name exists, then its own InnerClasses entry must show that it is
   * the member type; otherwise, the type that the identifiers name cannot be determined, because a
   * caller could read that class as the member type. If no such class file exists, then no class
   * can be misread, and the binary name still serves in a descriptor.
   *
   * @param binaryName the binary name of a member type that cannot be loaded, such as {@code p.C$N}
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of the
   *     member type
   * @return the binary name of the type that {@code identifiers} names, or null if it cannot be
   *     determined
   */
  private static @Nullable @BinaryName String unloadableMemberBinaryName(
      @BinaryName String binaryName, @Identifier String[] identifiers, int start) {
    String result = binaryName;
    InnerClassesAttribute attribute =
        start == identifiers.length ? null : readInnerClassesAttribute(binaryName);
    for (int i = start; i < identifiers.length; i++) {
      DeclaredMemberType declared =
          attribute == null ? null : attribute.memberTypes().get(identifiers[i]);
      @SuppressWarnings("signature") // a binary name, `$`, and an identifier
      @BinaryName String memberName = result + "$" + identifiers[i];
      if (declared == null || !declared.binaryName().equals(memberName)) {
        // The class file declares no such member type, or it records an unconventional binary
        // name for it, which a class file that was edited or rewritten can do.
        return null;
      }
      InnerClassesAttribute memberAttribute = readInnerClassesAttribute(memberName);
      if (memberAttribute == null
          ? hasClassFile(memberName)
          : !(result.equals(memberAttribute.declaringClass())
              && identifiers[i].equals(memberAttribute.simpleName()))) {
        // A class file with the member type's binary name exists, but it is not shown to be that
        // of the member type.
        return null;
      }
      result = memberName;
      attribute = memberAttribute;
    }
    return result;
  }

  /**
   * Returns the binary name of the type that {@code identifiers} names, where {@code clazz} is the
   * type that the elements of {@code identifiers} before index {@code start} name. Each remaining
   * identifier names a member type, declared or inherited, of a class on the classpath. If an
   * identifier names no member type of the type that the preceding identifiers name, the result is
   * that type's binary name followed by the identifier and the ones after it, each preceded by
   * {@code $}. For example, the result for {@code Map.Missing.X}, where {@code Map} is {@code
   * java.util.Map}, is {@code java.util.Map$Missing$X}. If {@code guess} is false, the result is
   * instead null in that case, because such a guess could be the binary name of an unrelated class,
   * such as a top-level class whose name contains {@code $}.
   *
   * @param clazz a class on the classpath
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of {@code
   *     clazz}
   * @param guess whether to guess a binary name when an identifier names no member type
   * @return the binary name of the type that {@code identifiers} names, or null if {@code guess} is
   *     false and an identifier names no member type
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  @SuppressWarnings("signature") // the name of a non-array class
  private static @Nullable @BinaryName String classMemberBinaryName(
      Class<?> clazz, @Identifier String[] identifiers, int start, boolean guess) {
    for (int i = start; i < identifiers.length; i++) {
      Object nestedType = classMemberType(clazz, identifiers[i], null);
      if (nestedType instanceof Class<?> nestedClass) {
        clazz = nestedClass;
      } else if (nestedType == null) {
        return guess ? memberBinaryNameGuess(clazz.getName(), identifiers, i) : null;
      } else if (nestedType instanceof UnloadableMemberType unloadable) {
        // `clazz` declares the member type, so its binary name is known even though it cannot be
        // loaded, but its member types are known only from the class files.
        String result = unloadableMemberBinaryName(unloadable.binaryName(), identifiers, i + 1);
        if (result == null) {
          throw new UndeterminedNameException();
        }
        return result;
      } else {
        // Whether `identifiers[i]` names a member type of `clazz` cannot be determined.  A guess
        // could be the binary name of an unrelated class, such as a top-level class whose name
        // contains `$`.
        throw new UndeterminedNameException();
      }
    }
    return clazz.getName();
  }

  /**
   * A value for the package of an inheritance path, in {@link #classMemberType}, whose classes are
   * not all in one package. It is not the name of any package.
   */
  private static final String MIXED_PACKAGES = "<mixed packages>";

  /**
   * The result of a search for a member type that cannot be determined, because a class that the
   * search reaches cannot be read. It is distinct from null, which means that there is no such
   * member type, so that a search that reaches an unreadable class does not continue with other
   * supertypes or outer scopes, which could yield a type that the name does not denote.
   */
  private enum UndeterminedMemberType {
    /** The only value. */
    INSTANCE
  }

  /**
   * Returns the member type named {@code identifier} that a class on the classpath declares or
   * inherits, and that is inherited by the subclasses of {@code clazz} along an inheritance path.
   *
   * <p>An <em>inheritance path</em> is a sequence of types, each a direct supertype of the one
   * before it, that starts at the type whose member type is sought and ends at a type that declares
   * the member type. For example, if {@code Sub extends Middle}, {@code Middle extends Base}, and
   * {@code Base} declares {@code Inner}, then {@code Sub}, {@code Middle}, {@code Base} is an
   * inheritance path for {@code Sub.Inner}. The subclasses of {@code clazz} along the path are the
   * types that precede {@code clazz} on it.
   *
   * <p>A class inherits a member type of a supertype only if the member type is not private and is
   * accessible in the class (JLS 8.5). Therefore, a package-private member type is inherited along
   * an inheritance path only if every class on the path is in the member type's package. A member
   * type that {@code clazz} or one of its superclasses declares hides every member type of the same
   * name in that class's supertypes, even if the declared member type is not inherited along the
   * path. (Every member type of an interface is inherited, because it is implicitly public.)
   *
   * <p>If {@code subclassPackage} is null, then the result can be a member type, even a private
   * one, that {@code clazz} declares, because no subclass needs to inherit it.
   *
   * @param clazz a class on the classpath
   * @param identifier the simple name of a member type
   * @param subclassPackage the package of every subclass along the inheritance path that inherits
   *     the member types of {@code clazz}, {@link #MIXED_PACKAGES} if they are not all in one
   *     package, or null if {@code clazz} is the type whose member is sought; the unnamed package
   *     is {@code ""}
   * @return the member type named {@code identifier}, an {@link UnloadableMemberType} if {@code
   *     subclassPackage} is null and {@code clazz} declares the member type but it cannot be
   *     loaded, null if there is none, or {@link UndeterminedMemberType#INSTANCE} if it cannot be
   *     determined
   */
  private static @Nullable Object classMemberType(
      Class<?> clazz, @Identifier String identifier, @Nullable String subclassPackage) {
    List<Class<?>> worklist = new ArrayList<>();
    // For each element of `worklist`, the package of every class on the inheritance path from
    // `clazz` to it, excluding the element itself, as for `subclassPackage`.
    List<@Nullable String> pathPackages = new ArrayList<>();
    Set<Class<?>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    worklist.add(clazz);
    pathPackages.add(subclassPackage);
    // A class is reached only along the chain of superclasses, which is unique, so the first path
    // to a class is the only one.  An interface may be reached along several paths, but its member
    // types are public, so the path does not matter.
    for (int i = 0; i < worklist.size(); i++) {
      Class<?> c = worklist.get(i);
      String pathPackage = pathPackages.get(i);
      if (!seen.add(c)) {
        continue;
      }
      String cPackage = c.getPackageName();
      boolean packagePrivateInherited = pathPackage == null || pathPackage.equals(cPackage);
      try {
        Class<?> nestedType = declaredMemberType(c, identifier);
        if (nestedType != null) {
          if (pathPackage == null
              || isInheritedMemberType(c, nestedType, packagePrivateInherited)) {
            return nestedType;
          }
          // A member type that `c` declares hides every member type of the same name in the
          // supertypes of `c`, even if it is not inherited (JLS 8.5).
          continue;
        }
        String nextPathPackage = packagePrivateInherited ? cPackage : MIXED_PACKAGES;
        Class<?> superclass = c.getSuperclass();
        if (superclass != null) {
          worklist.add(superclass);
          pathPackages.add(nextPathPackage);
        }
        for (Class<?> iface : c.getInterfaces()) {
          worklist.add(iface);
          pathPackages.add(nextPathPackage);
        }
      } catch (LinkageError | SecurityException e) {
        // A class that `c` depends on cannot be loaded, or its class file is malformed, so the
        // member type of `c` named `identifier` or the supertypes of `c` cannot be read.
        // (`declaredMemberType` does not depend on the member types of `c` that it does not seek,
        // unless it cannot tell whether `c` declares the class with the member type's binary
        // name.)  The result cannot be determined:  if that member type cannot be read, then `c`
        // might declare a member type named `identifier`, and if the supertypes of `c` cannot be
        // read, then `c` might inherit one.  Continuing the search with the other types in
        // `worklist` could therefore return a member type that is not the one that `identifier`
        // names.
        return UndeterminedMemberType.INSTANCE;
      } catch (UnloadableMemberTypeException e) {
        // `c` declares the member type, which hides the ones in the supertypes of `c`, so do not
        // search them.
        if (pathPackage == null) {
          // The member type is the one sought, but it cannot be loaded.  Its binary name is known,
          // but its member types are known only from class files.  Null would mean that `c`
          // declares no such member type, which would let a later import on demand supply a type
          // of the same name.
          @SuppressWarnings("signature") // a binary name, `$`, and an identifier
          @BinaryName String binaryName = c.getName() + "$" + identifier;
          return new UnloadableMemberType(binaryName);
        }
        if (!mayInheritDeclaredMemberType(c, identifier, packagePrivateInherited)) {
          // The class file of `c` shows that the member type is not inherited along the path, such
          // as because it is private, so a member type of another supertype can be inherited
          // instead (JLS 8.5).
          continue;
        }
        // Whether the member type is inherited along the path cannot be determined.  If it is,
        // then it is the member type that `identifier` names, or the name is ambiguous; if it is
        // not, then a member type of another supertype can be inherited instead.  Continuing the
        // search with the other types in `worklist` could therefore return a member type that is
        // not the one that `identifier` names.
        return UndeterminedMemberType.INSTANCE;
      }
    }
    return null;
  }

  /**
   * Thrown when a class on the classpath declares a member type, according to the class's class
   * file, but the member type cannot be loaded, such as because its class file is missing or
   * malformed or because a class that it depends on is not on the classpath.
   */
  private static class UnloadableMemberTypeException extends Exception {
    /** Unique identifier for serialization. */
    private static final long serialVersionUID = 20261204L;

    /** Creates an UnloadableMemberTypeException. */
    UnloadableMemberTypeException() {
      super();
    }
  }

  /**
   * Returns the member type named {@code identifier} that a class on the classpath declares,
   * whether or not it is inherited.
   *
   * @param c a class on the classpath
   * @param identifier the simple name of a member type
   * @return the member type named {@code identifier} that {@code c} declares, or null if there is
   *     none
   * @throws UnloadableMemberTypeException if {@code c} declares a member type named {@code
   *     identifier}, but it cannot be loaded, such as because its class file is missing or
   *     malformed or because the class loader refuses it
   * @throws LinkageError if {@code c} declares a member type named {@code identifier}, but the
   *     class whose binary name is that of the member type is loadable and is not confirmed to be
   *     that member type, such as because the class files disagree about whether {@code c} declares
   *     it; if no class with the member type's binary name is a member type of {@code c}, the class
   *     file of {@code c} cannot be read, and the member types of {@code c} cannot be read or
   *     disagree with their binary names about their simple names, so that whether {@code c}
   *     declares a member type named {@code identifier} cannot be determined; or if the class file
   *     of {@code c} records an unconventional binary name for the member type, and the class with
   *     that binary name is not confirmed to be the member type
   * @throws SecurityException if {@code c} declares a member type named {@code identifier}, but the
   *     class whose binary name is that of the member type is loadable and the class loader refuses
   *     to load the class that it names as its declaring class
   */
  private static @Nullable Class<?> declaredMemberType(Class<?> c, @Identifier String identifier)
      throws UnloadableMemberTypeException {
    // Load only the member type's binary name (JLS 13.1), rather than calling
    // `c.getDeclaredClasses()`, which fails if any member type of `c` is not on the classpath.
    @SuppressWarnings("signature") // the binary name of a non-array class, `$`, and an identifier
    @ClassGetName String candidateName = c.getName() + "$" + identifier;
    Class<?> candidate;
    try {
      candidate = Class.forName(candidateName, false, ToIndexFileConverter.class.getClassLoader());
    } catch (ClassNotFoundException | LinkageError | SecurityException e) {
      // No class file has the member type's binary name, or one does but it cannot be loaded:  a
      // class that it depends on, such as its superclass, is not on the classpath, it is
      // malformed, or the class loader refuses it, such as because its signer differs from that of
      // another class in its package.  The class with that binary name might be unrelated to `c`,
      // so the member types that `c` lists decide whether `c` declares the member type.
      candidate = null;
    }
    // A class file with the member type's binary name need not be that of a member type of `c`;
    // it can be that of an unrelated class, such as a top-level class whose name contains `$`, or
    // a member type of a member type of `c`, such as `c$A$B` for the identifier `A$B`.
    @Nullable SecurityException refusedCandidate = null;
    @Nullable LinkageError unreadableCandidate = null;
    if (candidate != null) {
      try {
        if (candidate.getDeclaringClass() == c && candidate.getSimpleName().equals(identifier)) {
          return candidate;
        }
      } catch (LinkageError e) {
        // The class files of `candidate` and of the class that it names as its declaring class
        // disagree about whether `candidate` is a member type, or that class cannot be loaded.
        // Either way, `candidate` is not confirmed to be a member type of `c`.
        unreadableCandidate = e;
      } catch (SecurityException e) {
        // The class loader refuses to load the class that `candidate` names as its declaring
        // class, such as because its signer differs from that of another class in its package.
        // `candidate` is not confirmed to be a member type of `c`.
        refusedCandidate = e;
      }
    }
    // No class with the member type's binary name is a member type of `c`.  Whether `c` declares
    // a member type named `identifier` is decided by the member types that `c` lists, whether or
    // not their class files can be loaded.
    if (!declaresMemberTypeNamed(c, identifier)) {
      return null;
    }
    // The class file of `c` records the binary name of each member type that it declares.  That
    // is conventionally `candidateName` (JLS 13.1), but a class file that was edited or rewritten
    // can record another binary name, which then is the member type's.
    String recordedName = recordedMemberTypeBinaryName(c, identifier);
    if (recordedName != null && !recordedName.equals(candidateName)) {
      try {
        Class<?> recorded =
            Class.forName(recordedName, false, ToIndexFileConverter.class.getClassLoader());
        // Validate the class with the recorded binary name as `candidate` is validated above.
        if (recorded.getDeclaringClass() == c && recorded.getSimpleName().equals(identifier)) {
          return recorded;
        }
      } catch (ClassNotFoundException | LinkageError | SecurityException e) {
        // The class with the recorded binary name cannot be loaded, or it is not confirmed to be a
        // member type of `c`; see below.
      }
      // The binary name of the member type is not `candidateName`, so the caller must not use
      // that name for an unloadable member type.  Which class the member type is cannot be
      // determined.
      throw new IncompatibleClassChangeError(
          recordedName
              + " is not confirmed to be the member type "
              + identifier
              + " of "
              + c.getName());
    }
    if (candidate == null) {
      // `c` declares the member type, which hides the member types of the same name in the
      // supertypes of `c` (JLS 8.5), so the caller must not search them.
      throw new UnloadableMemberTypeException();
    }
    // `c` declares the member type, but the class with its binary name is not that member type.
    // Whether the member type is inherited cannot be determined.
    if (unreadableCandidate != null) {
      throw unreadableCandidate;
    }
    if (refusedCandidate != null) {
      throw refusedCandidate;
    }
    throw new IncompatibleClassChangeError(
        candidateName + " is not a member type of " + c.getName() + ", which declares one");
  }

  /**
   * Returns true if a class on the classpath declares a member type named {@code identifier},
   * whether or not the member type can be loaded. This method consults the InnerClasses attribute
   * of the class file of {@code c} (see {@link #readDeclaredMemberTypeNames}), which lists every
   * member type that {@code c} declares, even one whose class file is missing or cannot be loaded.
   * If that class file cannot be read, then this method consults the member types that {@code c}
   * declares according to reflection.
   *
   * @param c a class on the classpath
   * @param identifier the simple name of a member type
   * @return true if {@code c} declares a member type named {@code identifier}
   * @throws LinkageError if the class file of {@code c} cannot be read and a member type of {@code
   *     c} cannot be loaded, or its class file disagrees with its binary name about whether its
   *     simple name is {@code identifier}, so that whether {@code c} declares a member type named
   *     {@code identifier} cannot be determined
   */
  private static boolean declaresMemberTypeNamed(Class<?> c, @Identifier String identifier) {
    Map<String, DeclaredMemberType> memberTypeNames = declaredMemberTypeNames.get(c).orElse(null);
    if (memberTypeNames != null) {
      return memberTypeNames.containsKey(identifier);
    }
    // The class file of `c` cannot be read, such as because it is not available as a resource.
    // `getDeclaredClasses()` throws a LinkageError if a member type of `c` cannot be loaded; then
    // `c` might declare a member type named `identifier` whose class file is not on the classpath.
    String memberTypePrefix = c.getName() + "$";
    for (Class<?> memberType : c.getDeclaredClasses()) {
      // The simple name of a member type comes from the member type's own class file.  If that
      // class file was edited or rewritten, the simple name can disagree with the binary name,
      // which is the binary name of `c`, `$`, and the simple name (JLS 13.1).  Then the simple name
      // of the member type is unknown.
      boolean simpleNameMatches = memberType.getSimpleName().equals(identifier);
      boolean binaryNameMatches = memberType.getName().equals(memberTypePrefix + identifier);
      if (simpleNameMatches && binaryNameMatches) {
        return true;
      }
      if (simpleNameMatches || binaryNameMatches) {
        throw new IncompatibleClassChangeError(
            memberType.getName()
                + " has simple name "
                + memberType.getSimpleName()
                + ", which disagrees with its binary name as a member type of "
                + c.getName());
      }
    }
    return false;
  }

  /**
   * Returns false if the class file of a class on the classpath shows that a member type that the
   * class declares is not inherited along an inheritance path, as {@link #isInheritedMemberType}
   * determines for a member type that can be loaded. The InnerClasses attribute of the class file
   * records the access modifiers of each member type (JVMS 4.7.6), even one that cannot be loaded.
   *
   * @param c a class on the classpath
   * @param identifier the simple name of a member type that {@code c} declares
   * @param packagePrivateInherited whether a package-private member type of {@code c} is inherited
   *     along the inheritance path
   * @return false if the member type is not inherited along the inheritance path, true if it is or
   *     if the class file of {@code c} does not show whether it is
   */
  private static boolean mayInheritDeclaredMemberType(
      Class<?> c, @Identifier String identifier, boolean packagePrivateInherited) {
    if (c.isInterface()) {
      // A member type of an interface is implicitly public.
      return true;
    }
    Integer accessFlags = declaredMemberTypeAccessFlags(c, identifier);
    if (accessFlags == null) {
      return true;
    }
    // The access flags of the InnerClasses attribute have the values of the corresponding
    // constants of `Modifier`.
    if (java.lang.reflect.Modifier.isPrivate(accessFlags)) {
      return false;
    }
    return packagePrivateInherited
        || java.lang.reflect.Modifier.isPublic(accessFlags)
        || java.lang.reflect.Modifier.isProtected(accessFlags);
  }

  /**
   * Returns the access flags of a member type that a class on the classpath declares, according to
   * the InnerClasses attribute of the class's class file (JVMS 4.7.6), which records them even for
   * a member type that cannot be loaded. The flags have the values of the corresponding constants
   * of {@link java.lang.reflect.Modifier}.
   *
   * @param c a class on the classpath
   * @param identifier the simple name of a member type
   * @return the access flags of the member type of {@code c} named {@code identifier}, or null if
   *     the class file of {@code c} cannot be read or lists no such member type
   */
  private static @Nullable Integer declaredMemberTypeAccessFlags(
      Class<?> c, @Identifier String identifier) {
    Map<String, DeclaredMemberType> memberTypes = declaredMemberTypeNames.get(c).orElse(null);
    DeclaredMemberType memberType = memberTypes == null ? null : memberTypes.get(identifier);
    return memberType == null ? null : memberType.accessFlags();
  }

  /**
   * Returns the binary name of a member type that a class on the classpath declares, according to
   * the InnerClasses attribute of the class's class file (JVMS 4.7.6). It is conventionally the
   * binary name of the class, {@code $}, and the simple name of the member type (JLS 13.1), but a
   * class file that was edited or rewritten can record another.
   *
   * @param c a class on the classpath
   * @param identifier the simple name of a member type
   * @return the binary name of the member type of {@code c} named {@code identifier}, or null if
   *     the class file of {@code c} cannot be read or lists no such member type
   */
  private static @Nullable @BinaryName String recordedMemberTypeBinaryName(
      Class<?> c, @Identifier String identifier) {
    Map<String, DeclaredMemberType> memberTypes = declaredMemberTypeNames.get(c).orElse(null);
    DeclaredMemberType memberType = memberTypes == null ? null : memberTypes.get(identifier);
    return memberType == null ? null : memberType.binaryName();
  }

  /**
   * A member type that a class declares, according to an entry of the InnerClasses attribute of the
   * class's class file (JVMS 4.7.6).
   *
   * @param binaryName the binary name of the member type, from the entry's {@code
   *     inner_class_info_index}
   * @param accessFlags the entry's {@code inner_class_access_flags}
   */
  private record DeclaredMemberType(@BinaryName String binaryName, int accessFlags) {}

  /**
   * For each class on the classpath, a map from the simple name of each member type that the class
   * declares to its binary name and access flags, as {@link #readDeclaredMemberTypeNames(Class)}
   * returns it, or an empty Optional if the class's class file cannot be read.
   */
  private static final ClassValue<Optional<Map<String, DeclaredMemberType>>>
      declaredMemberTypeNames =
          new ClassValue<Optional<Map<String, DeclaredMemberType>>>() {
            @Override
            protected Optional<Map<String, DeclaredMemberType>> computeValue(Class<?> c) {
              return Optional.ofNullable(readDeclaredMemberTypeNames(c));
            }
          };

  /**
   * Returns the simple names of the member types that a class declares, according to the
   * InnerClasses attribute of its class file (JVMS 4.7.6), each mapped to its binary name and its
   * {@code inner_class_access_flags}. Unlike {@link Class#getDeclaredClasses}, this method does not
   * load the member types, so it succeeds even if the class file of a member type is missing,
   * malformed, or depends on a class that is not on the classpath.
   *
   * @param c a class on the classpath
   * @return a map from the simple name of each member type that {@code c} declares to its binary
   *     name and access flags, or null if the class file of {@code c} cannot be read
   */
  private static @Nullable Map<String, DeclaredMemberType> readDeclaredMemberTypeNames(Class<?> c) {
    InputStream stream;
    try {
      stream = openDefiningClassFile(c);
    } catch (IOException | RuntimeException e) {
      // The class file cannot be opened.
      return null;
    }
    InnerClassesAttribute attribute = readInnerClassesAttribute(stream);
    return attribute == null ? null : attribute.memberTypes();
  }

  /**
   * Returns the information in the InnerClasses attribute of the class file of the class with the
   * given binary name, which {@link #readDeclaredMemberTypeNames(Class)} also reads. The class need
   * not be loadable.
   *
   * @param binaryName the binary name of a class whose class file might be on the classpath
   * @return the member types that the class declares, and the declaring class and simple name of
   *     the class itself, or null if its class file cannot be found or read
   */
  private static @Nullable InnerClassesAttribute readInnerClassesAttribute(
      @BinaryName String binaryName) {
    String resourceName = binaryName.replace('.', '/') + ".class";
    ClassLoader loader = ToIndexFileConverter.class.getClassLoader();
    return readInnerClassesAttribute(
        loader == null
            ? ClassLoader.getSystemResourceAsStream(resourceName)
            : loader.getResourceAsStream(resourceName));
  }

  /**
   * The information that the converter uses from the InnerClasses attribute of a class file (JVMS
   * 4.7.6).
   *
   * @param memberTypes a map from the simple name of each member type that the class declares to
   *     its binary name and {@code inner_class_access_flags}
   * @param declaringClass the binary name of the class that declares the class, according to the
   *     entry of the attribute for the class itself, or null if no entry shows the class to be a
   *     member type
   * @param simpleName the simple name of the class, according to the entry of the attribute for the
   *     class itself, or null if no entry shows the class to be a member type
   */
  private record InnerClassesAttribute(
      Map<String, DeclaredMemberType> memberTypes,
      @Nullable String declaringClass,
      @Nullable String simpleName) {}

  /**
   * Returns the information in the InnerClasses attribute of a class file, which {@link
   * #readDeclaredMemberTypeNames(Class)} also reads. Closes {@code stream}.
   *
   * @param stream the contents of the class file, or null if it cannot be found
   * @return the member types that the class declares, and the declaring class and simple name of
   *     the class itself, or null if the class file cannot be read
   */
  private static @Nullable InnerClassesAttribute readInnerClassesAttribute(
      @Nullable InputStream stream) {
    if (stream == null) {
      return null;
    }
    try (stream) {
      DataInputStream in = new DataInputStream(new BufferedInputStream(stream));
      if (in.readInt() != 0xCAFEBABE) {
        return null;
      }
      in.skipNBytes(4); // minor_version, major_version
      int constantPoolCount = in.readUnsignedShort();
      // The CONSTANT_Utf8 entries of the constant pool, and the name index of each CONSTANT_Class
      // entry.
      @Nullable String[] utf8Entries = new String[constantPoolCount];
      int[] classNameIndexes = new int[constantPoolCount];
      for (int i = 1; i < constantPoolCount; i++) {
        int tag = in.readUnsignedByte();
        switch (tag) {
          case 1 -> utf8Entries[i] = in.readUTF(); // Utf8
          case 7 -> classNameIndexes[i] = in.readUnsignedShort(); // Class
          case 8, 16, 19, 20 -> in.skipNBytes(2); // String, MethodType, Module, Package
          case 15 -> in.skipNBytes(3); // MethodHandle
          // Integer, Float, Fieldref, Methodref, InterfaceMethodref, NameAndType, Dynamic, and
          // InvokeDynamic
          case 3, 4, 9, 10, 11, 12, 17, 18 -> in.skipNBytes(4);
          case 5, 6 -> {
            // A Long or Double takes two entries of the constant pool (JVMS 4.4.5).
            in.skipNBytes(8);
            i++;
          }
          default -> {
            return null;
          }
        }
      }
      in.skipNBytes(2); // access_flags
      String thisClassName = utf8Entries[classNameIndexes[in.readUnsignedShort()]];
      if (thisClassName == null) {
        return null;
      }
      in.skipNBytes(2); // super_class
      in.skipNBytes(2L * in.readUnsignedShort()); // interfaces
      for (int fieldsOrMethods = 0; fieldsOrMethods < 2; fieldsOrMethods++) {
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
          in.skipNBytes(6); // access_flags, name_index, descriptor_index
          skipAttributes(in);
        }
      }
      Map<String, DeclaredMemberType> result = new HashMap<>();
      String declaringClass = null;
      String simpleName = null;
      int attributesCount = in.readUnsignedShort();
      for (int i = 0; i < attributesCount; i++) {
        String attributeName = utf8Entries[in.readUnsignedShort()];
        long attributeLength = Integer.toUnsignedLong(in.readInt());
        if (!"InnerClasses".equals(attributeName)) {
          in.skipNBytes(attributeLength);
          continue;
        }
        int numberOfClasses = in.readUnsignedShort();
        // Each entry has four u2 items (JVMS 4.7.6).  A length that disagrees with the number of
        // entries means that the class file is malformed, so its list of member types, even an
        // empty one, does not show which member types the class declares.
        if (attributeLength != 2L + 8L * numberOfClasses) {
          return null;
        }
        for (int j = 0; j < numberOfClasses; j++) {
          int innerClassInfoIndex = in.readUnsignedShort();
          int outerClassInfoIndex = in.readUnsignedShort();
          int innerNameIndex = in.readUnsignedShort();
          int innerClassAccessFlags = in.readUnsignedShort();
          // An entry describes a member type of `c` if its outer class is `c` (JVMS 4.7.6).  The
          // entries of a local or anonymous class have no outer class.
          String innerName = utf8Entries[innerNameIndex];
          String innerClassName = utf8Entries[classNameIndexes[innerClassInfoIndex]];
          if (innerClassName == null) {
            // The entry names no class, so the class file is malformed.
            return null;
          }
          String outerClassName =
              outerClassInfoIndex == 0 ? null : utf8Entries[classNameIndexes[outerClassInfoIndex]];
          if (thisClassName.equals(innerClassName)) {
            // The entry for the class itself, which the class file of every nested class has.
            declaringClass = outerClassName == null ? null : outerClassName.replace('/', '.');
            simpleName = innerName;
          } else if (thisClassName.equals(outerClassName) && innerName != null) {
            // A class file stores a binary name in internal form, with `/` for `.` (JVMS 4.2.1).
            @SuppressWarnings("signature") // a binary name in internal form, with `/` for `.`
            @BinaryName String memberTypeName = innerClassName.replace('/', '.');
            result.put(innerName, new DeclaredMemberType(memberTypeName, innerClassAccessFlags));
          }
        }
      }
      return new InnerClassesAttribute(result, declaringClass, simpleName);
    } catch (IOException | RuntimeException e) {
      // The class file cannot be read, or it is malformed, so that an index is out of bounds.
      return null;
    }
  }

  /**
   * Opens the class file of a class on the classpath, from the classpath entry that defined the
   * class. A class loader seeks a resource in each classpath entry in turn, so if the defining
   * entry no longer holds the class file, the class loader could find the class file of another
   * version of the class in a later entry. That class file could list different member types.
   *
   * @param c a class on the classpath
   * @return a stream of the class file of {@code c}, or null if it is not found or if it is found
   *     only in a classpath entry other than the one that defined {@code c}
   * @throws IOException if the class file cannot be opened
   */
  private static @Nullable InputStream openDefiningClassFile(Class<?> c) throws IOException {
    String path = c.getName().replace('.', '/') + ".class";
    URL resource = c.getResource("/" + path);
    if (resource == null) {
      return null;
    }
    CodeSource codeSource = c.getProtectionDomain().getCodeSource();
    URL location = codeSource == null ? null : codeSource.getLocation();
    // A class without a code source, such as one that the bootstrap class loader defines, comes
    // from a module image rather than from a classpath entry, so its resource is its class file.
    if (location != null) {
      String locationString = location.toString();
      String directory = locationString.endsWith("/") ? locationString : locationString + "/";
      // Ignore a fragment, such as the one that marks a class file of a multi-release JAR file.
      String resourceString = resource.toString();
      int fragment = resourceString.indexOf('#');
      if (fragment >= 0) {
        resourceString = resourceString.substring(0, fragment);
      }
      // A class file is in a directory, as `file:/dir/p/C.class` for the location `file:/dir/`, or
      // in a JAR file, as `jar:file:/lib.jar!/p/C.class` for the location `file:/lib.jar`.
      String jarPrefix = "jar:" + locationString + "!/";
      if (!resourceString.equals(directory + path)
          && !(resourceString.startsWith(jarPrefix)
              && isClassFileEntry(resourceString.substring(jarPrefix.length()), path))) {
        return null;
      }
    }
    return resource.openStream();
  }

  /**
   * Returns true if an entry of a JAR file is the class file at the given path. In a multi-release
   * JAR file, the class loader selects the entry for the running JDK, which can be a versioned
   * entry such as {@code META-INF/versions/9/p/C.class} for the path {@code p/C.class}.
   *
   * @param entry the name of an entry of a JAR file, such as {@code p/C.class}
   * @param path the path of a class file, relative to the root of a classpath entry, such as {@code
   *     p/C.class}
   * @return true if {@code entry} is {@code path} or a versioned entry for {@code path}
   */
  // Not private, so that it can be tested.
  static boolean isClassFileEntry(String entry, String path) {
    if (entry.equals(path)) {
      return true;
    }
    String versionsPrefix = "META-INF/versions/";
    if (entry.length() <= versionsPrefix.length() + path.length() + 1
        || !entry.startsWith(versionsPrefix)
        || !entry.endsWith("/" + path)) {
      return false;
    }
    String version = entry.substring(versionsPrefix.length(), entry.length() - path.length() - 1);
    return version.chars().allMatch(ch -> ch >= '0' && ch <= '9');
  }

  /**
   * Skips the attributes of a field or method in a class file (JVMS 4.7).
   *
   * @param in a class file, positioned at the {@code attributes_count} item of a field or method
   * @throws IOException if the class file cannot be read
   */
  private static void skipAttributes(DataInputStream in) throws IOException {
    int attributesCount = in.readUnsignedShort();
    for (int i = 0; i < attributesCount; i++) {
      in.skipNBytes(2); // attribute_name_index
      in.skipNBytes(Integer.toUnsignedLong(in.readInt()));
    }
  }

  /**
   * Returns true if a member type of a class on the classpath is inherited along an inheritance
   * path.
   *
   * @param c a class on the classpath
   * @param nestedType a member type that {@code c} declares
   * @param packagePrivateInherited whether a package-private member type of {@code c} is inherited
   *     along the inheritance path
   * @return true if {@code nestedType} is inherited along the inheritance path
   */
  private static boolean isInheritedMemberType(
      Class<?> c, Class<?> nestedType, boolean packagePrivateInherited) {
    if (c.isInterface()) {
      // A member type of an interface is implicitly public.
      return true;
    }
    int modifiers = nestedType.getModifiers();
    if (java.lang.reflect.Modifier.isPrivate(modifiers)) {
      return false;
    }
    return packagePrivateInherited
        || java.lang.reflect.Modifier.isPublic(modifiers)
        || java.lang.reflect.Modifier.isProtected(modifiers);
  }

  /**
   * Returns the member type named {@code identifier} that the classpath class with the same binary
   * name as {@code declaration} declares, whether or not it is inherited. A stub file often omits
   * some members of a type.
   *
   * @param declaration a type declaration in the stub file
   * @param identifier the simple name of a member type
   * @return the member type named {@code identifier} that the classpath class declares (a {@link
   *     Class}), null if there is no such classpath class or it declares no such member type, or
   *     {@link UndeterminedMemberType#INSTANCE} if it cannot be determined, such as because the
   *     class file of the classpath class cannot be read
   * @throws UnloadableMemberTypeException if the classpath class apparently declares a member type
   *     named {@code identifier}, but it cannot be loaded
   */
  private @Nullable Object classpathDeclaredMemberType(
      TypeDeclaration<?> declaration, @Identifier String identifier)
      throws UnloadableMemberTypeException {
    Class<?> clazz = classpathClass(declaration);
    if (clazz == null) {
      // A class file with the binary name of `declaration` that cannot be read might declare a
      // member type named `identifier`, which would hide every type of the same name that a search
      // would otherwise find.
      return unreadableClasspathClasses.contains(declaration)
          ? UndeterminedMemberType.INSTANCE
          : null;
    }
    try {
      return declaredMemberType(clazz, identifier);
    } catch (LinkageError | SecurityException e) {
      // The classpath class might declare a member type named `identifier`, which would hide every
      // type of the same name that a search would otherwise find.  (`declaredMemberType` already
      // loads the member type by its binary name, so it does not depend on the other member types
      // of the classpath class.)
      return UndeterminedMemberType.INSTANCE;
    }
  }

  /**
   * Returns the member type named {@code identifier} that {@code declaration} inherits from its
   * supertypes.
   *
   * @param declaration a type declaration in the stub file
   * @param identifier the simple name of a member type
   * @return the inherited member type: a {@link TypeDeclaration} if the stub file declares it, a
   *     {@link Class} if it is on the classpath, null if there is none, or {@link
   *     UndeterminedMemberType#INSTANCE} if it cannot be determined
   */
  private @Nullable Object inheritedMemberType(
      TypeDeclaration<?> declaration, @Identifier String identifier) {
    return inheritedMemberType(declaration, identifier, false);
  }

  /**
   * Returns the member type named {@code identifier} that {@code declaration} inherits from its
   * supertypes, and that is inherited by the subtypes of {@code declaration} along an inheritance
   * path (as defined at {@link #classMemberType(Class, String, String)}).
   *
   * <p>Applying the constraint of the whole inheritance path while choosing among the supertypes,
   * rather than afterward, lets a member type that a subtype along the path does not inherit yield
   * to one, from a later supertype, that every subtype along the path inherits.
   *
   * @param declaration a type declaration in the stub file
   * @param identifier the simple name of a member type
   * @param mixedPackages true if {@code declaration} and its subtypes along the inheritance path
   *     are not all in one package
   * @return the inherited member type: a {@link TypeDeclaration} if the stub file declares it, a
   *     {@link Class} if it is on the classpath, null if there is none, or {@link
   *     UndeterminedMemberType#INSTANCE} if it cannot be determined
   */
  private @Nullable Object inheritedMemberType(
      TypeDeclaration<?> declaration, @Identifier String identifier, boolean mixedPackages) {
    Map<InheritedMemberTypeKey, Cached<@Nullable Object>> cache =
        inheritedMemberTypesCache.computeIfAbsent(declaration, d -> new HashMap<>());
    InheritedMemberTypeKey key = new InheritedMemberTypeKey(identifier, mixedPackages);
    // Within a search, reuse a cached result only if cyclic inheritance would not cut a fresh
    // search short at a type whose search is in progress.  In an acyclic hierarchy, that holds for
    // every cached
    // result that the search reaches, such as the shared supertype of a diamond.
    Cached<@Nullable Object> cached = cache.get(key);
    if (cached != null && isReusable(cached)) {
      if (inheritanceVisited != null) {
        inheritanceVisited.add(cached.visited());
      }
      return cached.value();
    }
    boolean outermost = inheritanceVisiting.isEmpty();
    if (outermost) {
      inheritanceCycleCutCount = 0;
      inheritanceCycleCutLimitReported = false;
    } else if (inheritanceCycleCutCount >= MAX_CYCLE_CUT_RESULTS) {
      // Cyclic inheritance has cut too many searches short; see MAX_CYCLE_CUT_RESULTS.  Give up,
      // and treat the result as cut short, so that no cache outlives the outermost call with it.
      if (!inheritanceCycleCutLimitReported) {
        // Report the limit once per outermost call, even if searches that were in progress when
        // the count reached the limit have since taken it past the limit.
        inheritanceCycleCutLimitReported = true;
        System.err.printf(
            "ToIndexFileConverter: cyclic inheritance in the stub file cut short more than %d"
                + " searches for member type %s inherited by %s; treating it as undetermined%n",
            MAX_CYCLE_CUT_RESULTS, identifier, declaration.getNameAsString());
      }
      inheritanceCycleCut = true;
      return UndeterminedMemberType.INSTANCE;
    }
    Map<InheritedMemberTypeKey, List<CycleCutResult>> cycleCache =
        inheritedMemberTypesCycleCache.get(declaration);
    List<CycleCutResult> cycleCuts = cycleCache == null ? null : cycleCache.get(key);
    if (cycleCuts != null) {
      for (CycleCutResult cycleCut : cycleCuts) {
        if (isReusable(cycleCut)) {
          // Cyclic inheritance cut that result short, so it cuts the caller's result short too.
          inheritanceCycleCut = true;
          if (inheritanceVisited != null) {
            inheritanceVisited.add(cycleCut.cached().visited());
          }
          return cycleCut.cached().value();
        }
      }
    }
    boolean enclosingCycleCut = inheritanceCycleCut;
    inheritanceCycleCut = false;
    Set<Visited> enclosingVisited = inheritanceVisited;
    // The nodes of the nested computations and reused results.  The node of this computation
    // refers to them rather than copying the type declarations that they record.
    Set<Visited> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    inheritanceVisited = visited;
    Visited node = null;
    try {
      Object result = inheritedMemberTypeUncached(declaration, identifier, mixedPackages);
      // A result is incomplete if cyclic inheritance cut its search short at a type whose search
      // was already in progress.  That holds for the outermost call too:  a search of
      // `declaration` for another member type, such as one that a supertype's name uses, can be
      // cut short at `declaration`.  An incomplete result depends on the order of the lookups, so
      // this method does not store it in the cache.  This method leaves `inheritanceCycleCut` set
      // for its caller, so that `resolve` does not cache a resolution that the incomplete result
      // affected.
      node = Visited.of(declaration, visited);
      if (!inheritanceCycleCut) {
        cache.put(key, new Cached<>(result, node));
      } else if (!outermost) {
        // Keep the results for other sets of types whose search is in progress, rather than
        // replacing them.  A search that returns to this type with each of those sets in turn
        // would otherwise recompute the result for each set every time.
        inheritanceCycleCutCount++;
        inheritedMemberTypesCycleCache
            .computeIfAbsent(declaration, d -> new HashMap<>())
            .computeIfAbsent(key, k -> new ArrayList<>())
            .add(
                new CycleCutResult(
                    new Cached<>(result, node), node.declarationsIn(inheritanceVisiting)));
      }
      return result;
    } finally {
      inheritanceCycleCut |= enclosingCycleCut;
      if (enclosingVisited != null) {
        enclosingVisited.add(node != null ? node : Visited.of(declaration, visited));
      }
      inheritanceVisited = enclosingVisited;
      if (outermost) {
        inheritedMemberTypesCycleCache.clear();
      }
    }
  }

  /**
   * Returns the member type named {@code identifier} that {@code declaration} inherits from its
   * supertypes, and that is inherited by the subtypes of {@code declaration} along an inheritance
   * path, without consulting the cache.
   *
   * @param declaration a type declaration in the stub file
   * @param identifier the simple name of a member type
   * @param mixedPackages true if {@code declaration} and its subtypes along the inheritance path
   *     are not all in one package
   * @return the inherited member type: a {@link TypeDeclaration} if the stub file declares it, a
   *     {@link Class} if it is on the classpath, null if there is none, or {@link
   *     UndeterminedMemberType#INSTANCE} if it cannot be determined
   */
  private @Nullable Object inheritedMemberTypeUncached(
      TypeDeclaration<?> declaration, @Identifier String identifier, boolean mixedPackages) {
    if (!inheritanceVisiting.add(declaration)) {
      inheritanceCycleCut = true;
      return null;
    }
    try {
      // The package of `declaration` and of every subtype along the inheritance path, as for the
      // `subclassPackage` argument of `classMemberType`.
      String pathPackage = mixedPackages ? MIXED_PACKAGES : stubPackage(declaration);
      for (ClassOrInterfaceType supertype : supertypes(declaration)) {
        Object superDecl = resolveSupertype(supertype);
        if (superDecl instanceof UndeterminedMemberType) {
          // The supertype might declare or inherit a member type named `identifier`, so a member
          // type of a later supertype or of an outer scope might not be the one that it names.
          return superDecl;
        }
        if (superDecl instanceof TypeDeclaration<?> superTypeDecl) {
          Object nestedType = stubSupertypeMemberType(superTypeDecl, identifier, pathPackage);
          // An undetermined result also ends the search, because a member type of a later
          // supertype might not be the one that `identifier` names.
          if (nestedType != null) {
            return nestedType;
          }
        } else if (superDecl instanceof Class<?> superClass) {
          Object nestedType = classMemberType(superClass, identifier, pathPackage);
          if (nestedType != null) {
            return nestedType;
          }
        }
      }
      if (declaration instanceof EnumDeclaration) {
        // The implicit superclass of an enum declares the member type `Enum.EnumDesc`.
        return classMemberType(Enum.class, identifier, pathPackage);
      }
      return null;
    } finally {
      inheritanceVisiting.remove(declaration);
    }
  }

  /**
   * Returns the member type named {@code identifier} that {@code superTypeDecl} declares or
   * inherits, and that is inherited by the subtypes of {@code superTypeDecl} along an inheritance
   * path (as defined at {@link #classMemberType(Class, String, String)}). {@code superTypeDecl} is
   * a direct supertype that the stub declaration of a type along the path names.
   *
   * <p>A member type that the supertype declares, in the stub file or on the classpath, hides every
   * member type of the same name in the supertype's own supertypes (JLS 8.5), even if it is not
   * inherited along the path because it is inaccessible. A member type that is not inherited does
   * not hide a member type of another supertype of the subtype, though.
   *
   * @param superTypeDecl a supertype, declared in the stub file, of a type along the path
   * @param identifier the simple name of a member type
   * @param pathPackage the package of every subtype of {@code superTypeDecl} along the inheritance
   *     path, or {@link #MIXED_PACKAGES} if they are not all in one package
   * @return the inherited member type: a {@link TypeDeclaration} if the stub file declares it, a
   *     {@link Class} if it is on the classpath, null if there is none or it is not inherited along
   *     the path, or {@link UndeterminedMemberType#INSTANCE} if it cannot be determined
   */
  private @Nullable Object stubSupertypeMemberType(
      TypeDeclaration<?> superTypeDecl, @Identifier String identifier, String pathPackage) {
    TypeDeclaration<?> nestedType = memberTypeDeclaration(superTypeDecl, identifier);
    if (nestedType != null) {
      return isInheritedStubMemberType(superTypeDecl, nestedType, pathPackage) ? nestedType : null;
    }
    // A stub file often omits some member types of a type that is on the classpath.
    Object classpathNestedType;
    try {
      classpathNestedType = classpathDeclaredMemberType(superTypeDecl, identifier);
    } catch (UnloadableMemberTypeException e) {
      // The member type hides the ones in the supertypes of `superTypeDecl`.
      // `classpathDeclaredMemberType` throws only if the classpath class is non-null.
      Class<?> classpathSupertype = classpathClass(superTypeDecl);
      if (classpathSupertype != null
          && !mayInheritDeclaredMemberType(
              classpathSupertype,
              identifier,
              classpathSupertype.getPackageName().equals(pathPackage))) {
        // The class file shows that the member type is not inherited along the path, such as
        // because it is private, so a member type of another supertype can be inherited instead.
        return null;
      }
      // Whether the member type is inherited along the path cannot be determined, as in
      // `classMemberType`.  If it is, then it is the member type that `identifier` names, or the
      // name is ambiguous; if it is not, then a member type of another supertype can be inherited
      // instead.
      return UndeterminedMemberType.INSTANCE;
    }
    if (classpathNestedType instanceof UndeterminedMemberType) {
      // The classpath class might declare a member type named `identifier`, which would hide the
      // ones in the supertypes of `superTypeDecl`.
      return classpathNestedType;
    }
    if (classpathNestedType instanceof Class<?> classpathNestedClass) {
      // `declaredMemberType` returns only a class whose declaring class is the classpath
      // counterpart of `superTypeDecl`.
      Class<?> classpathDeclaringType = classpathNestedClass.getDeclaringClass();
      if (classpathDeclaringType == null) {
        return UndeterminedMemberType.INSTANCE;
      }
      return isInheritedMemberType(
              classpathDeclaringType,
              classpathNestedClass,
              classpathDeclaringType.getPackageName().equals(pathPackage))
          ? classpathNestedClass
          : null;
    }
    return inheritedMemberType(
        superTypeDecl, identifier, !stubPackage(superTypeDecl).equals(pathPackage));
  }

  /**
   * Returns true if {@code member}, which {@code declaringType} declares, is inherited along an
   * inheritance path. As for {@link #isInheritedMemberType}, a member type is inherited only if it
   * is not private and it is accessible in every subtype along the path (JLS 8.5): it is public or
   * protected, it is a member of an interface or annotation interface (and so implicitly public),
   * or every subtype along the path is in its package.
   *
   * <p>A stub file can omit the access modifier of a member type. For such a member type, this
   * method uses the access modifier of the class on the classpath that has the same binary name, if
   * there is one, and otherwise treats the member type as public.
   *
   * @param declaringType a type declaration of the stub file
   * @param member a member type that {@code declaringType} declares
   * @param pathPackage the package of every subtype of {@code declaringType} along the inheritance
   *     path, or {@link #MIXED_PACKAGES} if they are not all in one package
   * @return true if {@code member} is inherited along the inheritance path
   */
  private boolean isInheritedStubMemberType(
      TypeDeclaration<?> declaringType, TypeDeclaration<?> member, String pathPackage) {
    if ((declaringType instanceof ClassOrInterfaceDeclaration classDecl && classDecl.isInterface())
        || declaringType instanceof AnnotationDeclaration) {
      // A member type of an interface is implicitly public.
      return true;
    }
    if (member.isPrivate()) {
      return false;
    }
    if (member.isPublic() || member.isProtected()) {
      return true;
    }
    // `classpathClass` returns only a member type of the classpath counterpart of `declaringType`,
    // not an unrelated class with the same binary name.
    Class<?> classpathMember = classpathClass(member);
    Class<?> classpathDeclaringType =
        classpathMember == null ? null : classpathMember.getDeclaringClass();
    if (classpathMember == null || classpathDeclaringType == null) {
      return true;
    }
    return isInheritedMemberType(
        classpathDeclaringType,
        classpathMember,
        classpathDeclaringType.getPackageName().equals(pathPackage));
  }

  /**
   * Returns the package of the given type declaration of the stub file.
   *
   * <p>A declaration that is not part of any compilation unit is in the package that the
   * {@linkplain #ToIndexFileConverter(PackageDeclaration, List, AScene) public constructor}
   * received.
   *
   * @param declaration a type declaration in the stub file
   * @return the package of {@code declaration}, or {@code ""} for the unnamed package
   */
  private @DotSeparatedIdentifiers String stubPackage(TypeDeclaration<?> declaration) {
    return importPackage(declaration.findCompilationUnit().orElse(null));
  }

  /**
   * Returns the supertypes that a type declaration of the stub file names in its {@code extends}
   * and {@code implements} clauses. The result does not include implicit supertypes; {@link
   * #inheritedMemberType} handles the implicit superclass {@code java.lang.Enum} of an enum.
   *
   * @param declaration a type declaration in the stub file
   * @return the supertypes of {@code declaration}
   */
  private static List<ClassOrInterfaceType> supertypes(TypeDeclaration<?> declaration) {
    if (declaration instanceof ClassOrInterfaceDeclaration classDecl) {
      List<ClassOrInterfaceType> result = new ArrayList<>(classDecl.getExtendedTypes());
      result.addAll(classDecl.getImplementedTypes());
      return result;
    } else if (declaration instanceof EnumDeclaration enumDecl) {
      return enumDecl.getImplementedTypes();
    } else if (declaration instanceof RecordDeclaration recordDecl) {
      return recordDecl.getImplementedTypes();
    }
    return Collections.emptyList();
  }

  /**
   * Returns the type that a supertype in the header of a type declaration of the stub file names.
   *
   * @param supertype a supertype in an {@code extends} or {@code implements} clause
   * @return a {@link TypeDeclaration} if the stub file declares the supertype, a {@link Class} if
   *     it is on the classpath, {@link UndeterminedMemberType#INSTANCE} if the type that the name
   *     denotes cannot be determined because a class that its resolution reaches cannot be read or
   *     loaded or if the name denotes a member type or other class that exists but cannot be
   *     loaded, or null if it is not found
   */
  private @Nullable Object resolveSupertype(ClassOrInterfaceType supertype) {
    @SuppressWarnings("signature") // https://tinyurl.com/cfissue/658 for getNameWithScope
    @FullyQualifiedName String typeName = supertype.getNameWithScope();
    @Identifier String[] identifiers = identifiers(typeName);
    Object declaration = enclosingDeclaration(supertype, identifiers);
    if (declaration instanceof TypeParameter) {
      return null;
    }
    if (declaration instanceof UnloadableMemberType) {
      // The name denotes a member type that cannot be loaded, or a member type of it.  Its binary
      // name is known, but its member types and supertypes cannot be read, so it might declare or
      // inherit any member type.  It is not an absent supertype, which a search could skip.
      return UndeterminedMemberType.INSTANCE;
    }
    if (identifiers.length == 1 && declaration instanceof TypeDeclaration<?> typeDecl) {
      // Use the declaration itself.  Recovering it from its binary name would fail for a detached
      // declaration, which no compilation unit contains.
      return typeDecl;
    }
    if (namedMemberType(declaration, identifiers) instanceof UnloadableMemberType) {
      // An identifier, such as `Edge` in `Outer.Edge`, names a member type that the classpath
      // counterpart of a stub type, or another class on the classpath, declares but that cannot be
      // loaded.  As above, the name denotes that member type, or a member type of it, which is not
      // an absent supertype.
      return UndeterminedMemberType.INSTANCE;
    }
    String binaryName;
    try {
      binaryName = classBinaryNameOrThrow(supertype, declaration, typeName, identifiers, true);
    } catch (UndeterminedNameException e) {
      return UndeterminedMemberType.INSTANCE;
    }
    if (binaryName == null) {
      // A class that is on the classpath but cannot be loaded, such as because a class that it
      // depends on is missing, is not absent:  it might declare or inherit the member type that a
      // search seeks.  Name resolution treats such a class as absent, so check whether the name
      // might denote one.
      return declaration == null
              && mightNameUnloadableClass(typeName, supertype.findCompilationUnit().orElse(null))
          ? UndeterminedMemberType.INSTANCE
          : null;
    }
    // If `isGuess` is true, then an identifier names no member type of the type that the preceding
    // identifiers name, or of the stub-declared type that an import on demand makes available, so
    // the supertype is not found.  The guess could be the binary name of an unrelated type, such as
    // a top-level class whose name contains `$`, whose supertypes and member types a search would
    // then read, so do not return the type that has that binary name.
    boolean isGuess = classBinaryName(supertype, declaration, typeName, identifiers, false) == null;
    TypeDeclaration<?> stubDecl =
        isGuess ? null : stubDeclarationOfBinaryName(supertype, binaryName);
    // A stub declaration of the class that the name denotes takes precedence over the class.  A
    // stub declaration that merely has the class's binary name, such as a top-level class
    // `p.Base$Deep` when the name denotes the member type `Deep` of the classpath class `p.Base`,
    // does not.  A name that denotes a type ends with the type's simple name.
    if (stubDecl != null
        && stubDecl.getNameAsString().equals(identifiers[identifiers.length - 1])) {
      // If the first identifier names no type in scope, as in a fully qualified name, then
      // `namedClasspathClass` cannot walk the name from a declaration.  Use the classpath class
      // with the binary name if the name spells its whole owner chain; then the name does not
      // denote a stub declaration with another owner chain.
      Class<?> clazz =
          declaration == null
              ? classpathClassSpelledBy(binaryName, identifiers)
              : namedClasspathClass(declaration, identifiers);
      if (clazz == null && declaration == null && !spellsEnclosingTypes(identifiers, stubDecl)) {
        // The first identifier names no type in scope, so the name, such as `p.A.B.C`, reached
        // `binaryName` through a package or an import.  It does not spell the names of the types
        // that enclose `stubDecl`, such as a top-level stub declaration `p.A$B` that declares `C`,
        // so it might denote a classpath class, such as the member type `C` of the member type `B`
        // of the class `p.A`, that merely has the binary name of `stubDecl`.
        try {
          clazz = loadClass(binaryName);
        } catch (ClassFormatError e) {
          // The declaration of the class cannot be read, so the stub declaration takes precedence.
          clazz = null;
        }
      }
      if (clazz != null && !isDeclaredLike(stubDecl, clazz)) {
        return clazz;
      }
      return stubDecl;
    }
    Class<?> clazz;
    try {
      clazz = loadClass(binaryName);
    } catch (ClassFormatError e) {
      // The class file of the class with that binary name cannot be read, such as because its
      // version is too new for this JVM.  That class might be the supertype, even if the binary
      // name is a guess such as `Owner$Missing`, so the supertype is not absent.
      return UndeterminedMemberType.INSTANCE;
    }
    if (clazz == null && existsButCannotBeLoaded(binaryName)) {
      // A class with that binary name exists but cannot be loaded, such as because a class that it
      // depends on is missing or its class file is missing.  An example is a member type that a
      // name via an import on demand, or a fully qualified name, denotes, which the stub
      // declaration of its enclosing type omits.  Its member types and supertypes cannot be read,
      // so it is not an absent supertype, which a search could skip.
      return UndeterminedMemberType.INSTANCE;
    }
    return isGuess ? null : clazz;
  }

  /**
   * Returns true if the last identifiers of a type name are the simple names of a type declaration
   * of the stub file and of the type declarations that enclose it, in order. For example, the
   * identifiers of {@code p.A$B.C} spell the member type {@code C} of a top-level type {@code A$B},
   * but those of {@code p.A.B.C} do not.
   *
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param declaration a type declaration in the stub file
   * @return true if the last identifiers of {@code identifiers} are the simple names of {@code
   *     declaration} and of the type declarations that enclose it
   */
  private static boolean spellsEnclosingTypes(
      @Identifier String[] identifiers, TypeDeclaration<?> declaration) {
    int i = identifiers.length - 1;
    @Nullable TypeDeclaration<?> decl = declaration;
    while (decl != null) {
      if (i < 0 || !identifiers[i].equals(decl.getNameAsString())) {
        return false;
      }
      decl = enclosingTypeDeclaration(decl);
      i--;
    }
    return true;
  }

  /**
   * Returns true if a class with the given binary name, which cannot be loaded, nonetheless exists:
   * the classpath has a class file for it, or it is a member type that its declaring class declares
   * according to that class's class file, or a member type of a class that exists but cannot be
   * loaded. Also returns true if that cannot be determined.
   *
   * @param binaryName the binary name of a class that cannot be loaded
   * @return true if a class with binary name {@code binaryName} exists or might exist
   */
  @SuppressWarnings("signature") // the parts of a binary name before and after its last `$`
  private static boolean existsButCannotBeLoaded(@BinaryName String binaryName) {
    if (hasClassFile(binaryName)) {
      return true;
    }
    int dollar = binaryName.lastIndexOf('$');
    if (dollar <= binaryName.lastIndexOf('.') + 1 || dollar == binaryName.length() - 1) {
      // `binaryName` is not that of a member type.
      return false;
    }
    @BinaryName String ownerName = binaryName.substring(0, dollar);
    @Identifier String identifier = binaryName.substring(dollar + 1);
    Class<?> owner;
    try {
      owner = loadClass(ownerName);
    } catch (ClassFormatError e) {
      // The class file of the owner cannot be read, so its member types cannot be determined.
      return true;
    }
    if (owner == null) {
      // If the owner exists, then its member types cannot be determined.
      return existsButCannotBeLoaded(ownerName);
    }
    try {
      return declaresMemberTypeNamed(owner, identifier);
    } catch (LinkageError | SecurityException e) {
      // Whether `owner` declares the member type cannot be determined.
      return true;
    }
  }

  /**
   * Returns true if the classpath has a class file for the given binary name, whether or not the
   * class can be loaded.
   *
   * @param binaryName a binary name
   * @return true if the classpath has a class file for {@code binaryName}
   */
  private static boolean hasClassFile(@BinaryName String binaryName) {
    String path = binaryName.replace('.', '/') + ".class";
    ClassLoader loader = ToIndexFileConverter.class.getClassLoader();
    try {
      URL resource =
          loader == null ? ClassLoader.getSystemResource(path) : loader.getResource(path);
      return resource != null;
    } catch (SecurityException e) {
      // The class loader refuses to look for the class file, so it might exist.
      return true;
    }
  }

  /**
   * Returns true if {@code name}, written in {@code cu}, might denote a class that is on the
   * classpath but that {@link #loadClass} does not load, such as because a class that it depends on
   * is missing. This method checks every interpretation of {@code name}: as a fully qualified name,
   * as a name in the package of {@code cu}, and as a name that an import of {@code cu} makes
   * available. It may return true for an interpretation that Java would not choose, which makes the
   * caller treat a type as undetermined rather than as absent.
   *
   * @param name a type name as written in Java source, not necessarily fully qualified
   * @param cu the stub file's compilation unit in which {@code name} is written, or null for a
   *     detached node
   * @return true if {@code name} might denote a class on the classpath that cannot be loaded
   */
  @SuppressWarnings("signature") // string concatenation of fully qualified names
  private boolean mightNameUnloadableClass(
      @FullyQualifiedName String name, @Nullable CompilationUnit cu) {
    ImportContext context = importContext(cu);
    List<String> candidates = new ArrayList<>();
    candidates.add(name);
    for (String declName : context.singleTypeImports()) {
      String qualifiedName = mergeImport(declName, name);
      if (qualifiedName != null) {
        candidates.add(qualifiedName);
      }
    }
    if (context.pkgName() != null) {
      candidates.add(context.pkgName() + "." + name);
    }
    for (String prefix : context.onDemandImports()) {
      candidates.add(prefix + "." + name);
    }
    candidates.add("java.lang." + name);
    for (String candidate : candidates) {
      // As in `loadClassBinaryName`, each `.` might separate a member type from its enclosing type.
      StringBuilder binaryName = new StringBuilder(candidate);
      int dot = binaryName.length();
      while (dot >= 0) {
        if (isUnloadable(binaryName.toString())) {
          return true;
        }
        dot = binaryName.lastIndexOf(".", dot - 1);
        if (dot >= 0) {
          binaryName.setCharAt(dot, '$');
        }
      }
    }
    return false;
  }

  /**
   * Returns true if the classpath has a class file for the given binary name, but {@link
   * #loadClass} does not load it, such as because a class that it depends on is missing.
   *
   * @param binaryName a binary name
   * @return true if the class named {@code binaryName} is on the classpath but cannot be loaded
   */
  @SuppressWarnings("signature") // a binary name is a class name for Class.forName
  private static boolean isUnloadable(@BinaryName String binaryName) {
    if (!hasClassFile(binaryName)) {
      return false;
    }
    try {
      return loadClass(binaryName) == null;
    } catch (ClassFormatError e) {
      // The class file cannot be read, so the class cannot be loaded.
      return true;
    }
  }

  /**
   * Returns the class on the classpath that {@code identifiers} names, if each identifier after the
   * first names a member type, declared or inherited, of the type that the preceding identifiers
   * name, and the last one, or {@code declaration} if there is only one identifier, is a class on
   * the classpath rather than a type that the stub file declares.
   *
   * @param declaration the type that the first element of {@code identifiers} denotes, as {@link
   *     #enclosingDeclaration} returns it
   * @param identifiers a type name that has been split at its {@code .} separators
   * @return the class on the classpath that {@code identifiers} names, or null if it names a type
   *     that the stub file declares, or if an identifier names no member type or one that cannot be
   *     determined
   */
  private @Nullable Class<?> namedClasspathClass(
      @Nullable Object declaration, @Identifier String[] identifiers) {
    return namedMemberType(declaration, identifiers) instanceof Class<?> clazz ? clazz : null;
  }

  /**
   * Returns the type that {@code identifiers} names, if each identifier after the first names a
   * member type, declared or inherited, of the type that the preceding identifiers name. Stops at
   * the first identifier that names no member type or one that cannot be loaded or determined.
   *
   * @param declaration the type that the first element of {@code identifiers} denotes, as {@link
   *     #enclosingDeclaration} returns it
   * @param identifiers a type name that has been split at its {@code .} separators
   * @return the {@link TypeDeclaration} or {@link Class} that {@code identifiers} names, an {@link
   *     UnloadableMemberType} if an identifier names a member type that cannot be loaded, {@link
   *     UndeterminedMemberType#INSTANCE} if the member type that an identifier names cannot be
   *     determined, or null if {@code declaration} is null or an identifier names no member type
   */
  private @Nullable Object namedMemberType(
      @Nullable Object declaration, @Identifier String[] identifiers) {
    Object type = declaration;
    int i = 1;
    for (; i < identifiers.length && type instanceof TypeDeclaration<?> typeDecl; i++) {
      type = memberType(typeDecl, identifiers[i]);
    }
    for (; i < identifiers.length && type instanceof Class<?> enclosingClass; i++) {
      type = classMemberType(enclosingClass, identifiers[i], null);
    }
    return type;
  }

  /**
   * Returns the class on the classpath with the given binary name, if {@code identifiers} spells
   * its whole owner chain: the last identifier is the simple name of the class, each earlier one is
   * the simple name of the class that declares the class that the next one names, and the
   * identifiers before the one that names a top-level class, if any, are the package of that
   * top-level class. For example, {@code p.A.B.N} spells the owner chain of the member type {@code
   * N} of the member type {@code B} of the top-level class {@code p.A}, but not that of the member
   * type {@code N} of the top-level class {@code p.A$B}, which has the same binary name.
   *
   * @param binaryName a binary name
   * @param identifiers a type name that has been split at its {@code .} separators
   * @return the class on the classpath named {@code binaryName}, or null if there is none, if it
   *     cannot be loaded, or if {@code identifiers} does not spell its whole owner chain
   */
  private static @Nullable Class<?> classpathClassSpelledBy(
      @BinaryName String binaryName, @Identifier String[] identifiers) {
    try {
      Class<?> clazz = loadClass(binaryName);
      Class<?> c = clazz;
      for (int i = identifiers.length - 1; c != null && i >= 0; i--) {
        if (!c.getSimpleName().equals(identifiers[i])) {
          return null;
        }
        Class<?> declaringClass = c.getDeclaringClass();
        if (declaringClass == null) {
          // `c` is top-level, so the identifiers before index `i`, if any, name its package.
          String pkg = String.join(".", Arrays.copyOfRange(identifiers, 0, i));
          return i == 0 || pkg.equals(c.getPackageName()) ? clazz : null;
        }
        c = declaringClass;
      }
      // The identifiers do not reach a top-level class, or there is no such class.
      return null;
    } catch (LinkageError | SecurityException e) {
      // The class, or a class that declares it, cannot be loaded or read.
      return null;
    }
  }

  /**
   * Returns true if {@code declaration} is declared as {@code clazz}, which has the same binary
   * name, is: each is a top-level type, or each is a member type with the same simple name, of
   * types that are declared alike. For example, a top-level stub declaration {@code p.Base$Deep} is
   * not declared like the member type {@code Deep} of the class {@code p.Base}.
   *
   * @param declaration a type declaration in the stub file
   * @param clazz a class on the classpath, with the same binary name as {@code declaration}
   * @return true if {@code declaration} is declared as {@code clazz} is, or if that cannot be
   *     determined because a class that declares {@code clazz} cannot be loaded or read
   */
  private static boolean isDeclaredLike(TypeDeclaration<?> declaration, Class<?> clazz) {
    TypeDeclaration<?> decl = declaration;
    Class<?> c = clazz;
    try {
      while (true) {
        TypeDeclaration<?> enclosing = enclosingTypeDeclaration(decl);
        Class<?> declaringClass = c.getDeclaringClass();
        if (enclosing == null || declaringClass == null) {
          // Two top-level types with the same binary name have the same name.
          return enclosing == null && declaringClass == null;
        }
        if (!c.getSimpleName().equals(decl.getNameAsString())) {
          return false;
        }
        decl = enclosing;
        c = declaringClass;
      }
    } catch (LinkageError | SecurityException e) {
      // The declaration of `clazz` cannot be read, so the stub declaration takes precedence.
      return true;
    }
  }

  /**
   * Returns the type declaration of the stub file that has the given binary name.
   *
   * <p>The declaration is in a compilation unit of the stub file whose package is the package of
   * {@code binaryName}. This method seeks a type in the unnamed package only in {@code node}'s
   * compilation unit, because no other package can refer to a type in the unnamed package.
   *
   * <p>A {@code $} in a binary name may separate a member type from its enclosing type, or it may
   * be part of an identifier, as in a class named {@code Base$Generated}. This method matches the
   * names of actual declarations, so it handles both.
   *
   * @param node a node in the stub file's AST
   * @param binaryName a binary name
   * @return the type declaration of the stub file whose binary name is {@code binaryName}, or null
   *     if there is none
   */
  @SuppressWarnings("signature") // a binary name's package, and the identifiers between `$`s
  private @Nullable TypeDeclaration<?> stubDeclarationOfBinaryName(
      Node node, @BinaryName String binaryName) {
    int lastDot = binaryName.lastIndexOf('.');
    String pkg = lastDot < 0 ? null : binaryName.substring(0, lastDot);
    String nameInPackage = binaryName.substring(lastDot + 1);
    CompilationUnit cu = node.findCompilationUnit().orElse(null);
    int end = -1;
    do {
      end = nameInPackage.indexOf('$', end + 1);
      if (end < 0) {
        end = nameInPackage.length();
      }
      TypeDeclaration<?> topLevel = stubTopLevelType(cu, pkg, nameInPackage.substring(0, end));
      if (topLevel != null) {
        TypeDeclaration<?> result = memberDeclarationOfBinaryName(topLevel, nameInPackage, end);
        if (result != null) {
          return result;
        }
      }
    } while (end < nameInPackage.length());
    return null;
  }

  /**
   * Returns the type declaration, at or within {@code declaration}, whose binary name without its
   * package is {@code nameInPackage}. Each {@code $} in {@code nameInPackage} at or after {@code
   * start} may separate a member type from its enclosing type or may be part of an identifier; this
   * method tries each possibility.
   *
   * @param declaration a type declaration in a stub file, whose binary name without its package is
   *     {@code nameInPackage.substring(0, start)}
   * @param nameInPackage a binary name without its package
   * @param start the index in {@code nameInPackage} just after the name of {@code declaration};
   *     either the length of {@code nameInPackage} or the index of a {@code $}
   * @return the type declaration whose binary name without its package is {@code nameInPackage}, or
   *     null if there is none
   */
  @SuppressWarnings("signature") // the identifiers between `$`s of a binary name
  private @Nullable TypeDeclaration<?> memberDeclarationOfBinaryName(
      TypeDeclaration<?> declaration, String nameInPackage, int start) {
    if (start == nameInPackage.length()) {
      return declaration;
    }
    int end = start;
    do {
      end = nameInPackage.indexOf('$', end + 1);
      if (end < 0) {
        end = nameInPackage.length();
      }
      TypeDeclaration<?> member =
          memberTypeDeclaration(declaration, nameInPackage.substring(start + 1, end));
      if (member != null) {
        TypeDeclaration<?> result = memberDeclarationOfBinaryName(member, nameInPackage, end);
        if (result != null) {
          return result;
        }
      }
    } while (end < nameInPackage.length());
    return null;
  }

  /**
   * Returns the binary name of the class that a fully qualified name refers to, or null if no such
   * class can be loaded. A fully qualified name does not indicate which of its dot-separated
   * components are packages and which are enclosing classes, so this method tries each possibility,
   * starting with the one that has the fewest enclosing classes.
   *
   * @param fqName a fully qualified class name
   * @return the binary name of the class that {@code fqName} refers to, or null
   */
  @SuppressWarnings("signature") // string manipulation of signature strings
  private static @Nullable @BinaryName String loadClassBinaryName(String fqName) {
    StringBuilder candidate = new StringBuilder(fqName);
    int dot = candidate.length();
    while (true) {
      if (loadClass(candidate.toString()) != null) {
        return candidate.toString();
      }
      dot = candidate.lastIndexOf(".", dot - 1);
      if (dot < 0) {
        return null;
      }
      candidate.setCharAt(dot, '$');
    }
  }

  /**
   * Combines a single-type import with a partially qualified name, yielding a fully qualified name.
   *
   * @param importName the type that a single-type import imports, such as {@code java.util.Map}
   * @param className the class name
   * @return fully qualified class name if resolution succeeds, null otherwise
   */
  @SuppressWarnings("signature") // string manipulation of signature strings
  private static @Nullable @FullyQualifiedName String mergeImport(
      String importName, @FullyQualifiedName String className) {
    if (importName.equals(className)) {
      return className;
    }
    String importEnd = importName.substring(importName.lastIndexOf('.') + 1);
    if (className.equals(importEnd) || className.startsWith(importEnd + ".")) {
      // The import supplies the prefix, such as in
      //   import a.b.C;
      //   C.D myvar;
      return importName + className.substring(importEnd.length());
    } else {
      // A single-type import makes available only the simple name of the type that it imports, so
      // it cannot supply a prefix for any other name.
      return null;
    }
  }

  /**
   * Finds the {@link Class} corresponding to a name.
   *
   * <p>A class whose class file cannot be read is not treated as absent: this method throws, so
   * that, for example, an unreadable superclass is not mistaken for an absent one, which would let
   * a member type search skip it.
   *
   * @param className a class name
   * @return the {@link Class} object corresponding to {@code className}, or null if none is found,
   *     a class that it depends on is not found or is incompatible with it, or the class loader
   *     refuses to load it
   * @throws ClassFormatError if the class file of {@code className} cannot be read, such as because
   *     it is malformed or its version is too new for this JVM. Such a class exists but its
   *     contents are unknown, so a caller must not treat it as absent.
   */
  private static @Nullable Class<?> loadClass(@ClassGetName String className) {
    assert className != null;
    try {
      return Class.forName(className, false, ToIndexFileConverter.class.getClassLoader());
    } catch (ClassFormatError e) {
      // A class whose class file cannot be read, such as one that is malformed or compiled for a
      // newer JDK, is not absent; see the method documentation.
      throw e;
    } catch (ClassNotFoundException | LinkageError | SecurityException e) {
      // Any other LinkageError, such as a NoClassDefFoundError or an IncompatibleClassChangeError,
      // means that the class cannot be linked.  The converter looks up the classpath counterpart of
      // every type that encloses a name, so such a class must not abort the conversion.
      return null;
    }
  }
}
