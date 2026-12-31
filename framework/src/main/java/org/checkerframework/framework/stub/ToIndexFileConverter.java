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
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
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
   * @param singleStaticImports the members that single-static-imports import, such as {@code
   *     java.util.Map.Entry} for {@code import static java.util.Map.Entry;}. Such an import makes
   *     available every static member with the given name, which might or might not include a
   *     member type.
   * @param onDemandImports the packages and types that type-imports-on-demand import from, such as
   *     {@code java.util} for {@code import java.util.*;}
   * @param staticOnDemandImports the types that static-imports-on-demand import from, such as
   *     {@code java.util.Map} for {@code import static java.util.Map.*;}. Such an import makes
   *     available only the static member types of the type.
   */
  private record ImportContext(
      @Nullable @DotSeparatedIdentifiers String pkgName,
      List<@FullyQualifiedName String> singleTypeImports,
      List<@FullyQualifiedName String> singleStaticImports,
      List<@FullyQualifiedName String> onDemandImports,
      List<@FullyQualifiedName String> staticOnDemandImports) {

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
        return new ImportContext(
            pkgName,
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList());
      }
      ArrayList<@FullyQualifiedName String> singles = new ArrayList<>(importDecls.size());
      ArrayList<@FullyQualifiedName String> singleStatics = new ArrayList<>();
      ArrayList<@FullyQualifiedName String> onDemands = new ArrayList<>(importDecls.size());
      ArrayList<@FullyQualifiedName String> staticOnDemands = new ArrayList<>();
      for (ImportDeclaration decl : importDecls) {
        // A stub file does not use a module import.
        if (decl.isModule()) {
          continue;
        }
        if (decl.isAsterisk()) {
          (decl.isStatic() ? staticOnDemands : onDemands).add(decl.getNameAsString());
        } else {
          // A static import can make a static member type available by its simple name.
          (decl.isStatic() ? singleStatics : singles).add(decl.getNameAsString());
        }
      }
      singles.trimToSize();
      singleStatics.trimToSize();
      onDemands.trimToSize();
      staticOnDemands.trimToSize();
      return new ImportContext(
          pkgName,
          Collections.unmodifiableList(singles),
          Collections.unmodifiableList(singleStatics),
          Collections.unmodifiableList(onDemands),
          Collections.unmodifiableList(staticOnDemands));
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
   * The annotation definitions in the input JAIF file, keyed by binary name and, when it is
   * unambiguous, by simple name.
   */
  private final Map<String, AnnotationDef> annotationDefs;

  /**
   * Maps a package name, such as {@code java.util}, to the compilation units of the stub file that
   * declare that package. A stub file has one compilation unit per {@code package} declaration, so
   * different compilation units can declare types in different packages. A list has more than one
   * element only when the stub file contains multiple {@code package} declarations.
   *
   * <p>It omits the compilation units in the unnamed package, because no other package can refer to
   * a type in the unnamed package. It is empty for a converter that the {@linkplain
   * #ToIndexFileConverter(PackageDeclaration, List, AScene, Map) public constructor} creates, which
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
   * written in it, to the binary name that the class name identifies and whether that class is a
   * member type that cannot be loaded, or to null if resolution fails, together with the type
   * declarations that the resolution searched for inherited member types. The compilation unit is
   * part of the key because its package and the types that it declares affect the result. It is an
   * identity map because a JavaParser node's {@code equals} and {@code hashCode} compare its whole
   * subtree, which is expensive.
   */
  private final IdentityHashMap<
          CompilationUnit, Map<@FullyQualifiedName String, Cached<@Nullable MemberName>>>
      resolveCache = new IdentityHashMap<>();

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
   * The type declarations of the stub file for which {@link #classpathClass} returned null, but for
   * which a class file with the same binary name might be the classpath counterpart: the class
   * cannot be read, such as because its version is too new for this JVM or it is its own superclass
   * or superinterface; or whether it is declared as the type declaration is cannot be determined,
   * because its declaring class cannot be read. Such a class might declare member types that the
   * stub file omits, so the member types of the type declaration cannot be determined. A type
   * declaration whose class cannot be linked is in {@link #unlinkableClasspathClasses} instead.
   */
  private final Set<TypeDeclaration<?>> undeterminedClasspathClasses =
      Collections.newSetFromMap(new IdentityHashMap<>());

  /**
   * The type declarations of the stub file for which {@link #classpathClass} returned null, but for
   * which a class file with the same binary name might be the classpath counterpart: the class
   * cannot be linked, such as because its superclass is not on the classpath; or whether it is
   * declared as the type declaration is cannot be determined, because its declaring class cannot be
   * linked. {@link #unlinkableClassDeclaredMemberType} finds the member types that the class is
   * known to declare, and uses the binary name of a member type to determine whether the class
   * might declare it if the class files that would show it cannot be read. The class might declare
   * another member type that the stub file omits and that hides an inherited one, so a member type
   * that such a type declaration appears to inherit is undetermined. A name for which the search
   * finds no member type is not undetermined, though: otherwise, every simple name in the body of
   * the type declaration, even {@code String}, would be unresolved.
   */
  private final Set<TypeDeclaration<?>> unlinkableClasspathClasses =
      Collections.newSetFromMap(new IdentityHashMap<>());

  /**
   * A cache for {@link #classFileMemberTypeNames}. Maps the binary name of a class to the member
   * types that its class file lists, or to null if the classpath has no such class file or it
   * cannot be read.
   */
  private final Map<@BinaryName String, @Nullable DeclaredMemberTypes>
      classFileMemberTypeNamesCache = new HashMap<>();

  /**
   * True if the current search by {@link #inheritedMemberType}, {@link #staticMemberType}, or
   * {@link #classMemberType(Class, String, String, CompilationUnit)} has passed a supertype, direct
   * or indirect, that is in {@link #unlinkableClasspathClasses} and in which it found no member
   * type. The supertype might declare the member type, so a member type that the search finds later
   * is undetermined. {@link #stubSupertypeMemberType} sets this field. Each of the three methods
   * that search clears it before each search, and restores it afterward.
   */
  private boolean skippedUnlinkable = false;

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
   * @param usePackage the package in which the name of the member type is written, or null not to
   *     check whether an inherited member type is accessible there
   * @param staticOnly true to skip an inherited member type that is not static
   */
  private record InheritedMemberTypeKey(
      @Identifier String identifier,
      boolean mixedPackages,
      @Nullable String usePackage,
      boolean staticOnly) {}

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
   * @param annotationDefs the annotation definitions in the input JAIF file, keyed by binary name
   *     and, when it is unambiguous, by simple name
   */
  public ToIndexFileConverter(
      @Nullable PackageDeclaration detachedPkgDecl,
      List<ImportDeclaration> detachedImportDecls,
      AScene scene,
      Map<String, AnnotationDef> annotationDefs) {
    this(
        ImportContext.of(detachedPkgDecl, detachedImportDecls),
        Collections.emptyList(),
        scene,
        annotationDefs);
  }

  /**
   * Creates a new ToIndexFileConverter.
   *
   * @param detachedImportContext the package and imports for a name in a detached node, which is
   *     not part of any compilation unit
   * @param compilationUnits the compilation units of a stub file, or an empty list if the converter
   *     does not consider the types that other compilation units declare
   * @param scene scene for visitor methods to fill in
   * @param annotationDefs the annotation definitions in the input JAIF file, keyed by binary name
   *     and, when it is unambiguous, by simple name
   */
  private ToIndexFileConverter(
      ImportContext detachedImportContext,
      List<CompilationUnit> compilationUnits,
      AScene scene,
      Map<String, AnnotationDef> annotationDefs) {
    this.scene = scene;
    this.annotationDefs = annotationDefs;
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
      Map<String, AnnotationDef> annotationDefs = IndexFileParser.parseFile(args[0], scene);

      if (args.length == 1) {
        convert(scene, annotationDefs, System.in, System.out);
        return;
      }

      for (int i = 1; i < args.length; i++) {
        String f0 = args[i];
        String f1 = (f0.endsWith(".astub") ? f0.substring(0, f0.length() - 6) : f0) + ".jaif";
        try (InputStream in = new BufferedInputStream(Files.newInputStream(Paths.get(f0)));
            OutputStream out = new BufferedOutputStream(new FileOutputStream(f1)); ) {
          convert(new AScene(scene), annotationDefs, in, out);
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
   * @param annotationDefs the annotation definitions in the JAIF file that {@code scene} was read
   *     from, keyed by binary name and, when it is unambiguous, by simple name
   * @param in stubfile contents
   * @param out the output stream for the JAIF file that holds the augmented scene
   * @throws ParseException if the stub file cannot be parsed
   * @throws DefException if two different definitions of the same annotation cannot be unified
   * @throws IOException if there is trouble with file reading or writing
   */
  // Not private, so that tests can call it.
  static void convert(
      AScene scene, Map<String, AnnotationDef> annotationDefs, InputStream in, OutputStream out)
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
    extractScene(iu, scene, annotationDefs);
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
   * @param annotationDefs the annotation definitions in the JAIF file that {@code scene} was read
   *     from, keyed by binary name and, when it is unambiguous, by simple name
   */
  private static void extractScene(
      StubUnit iu, AScene scene, Map<String, AnnotationDef> annotationDefs) {
    // Every name is written in a compilation unit, whose package and imports apply to it.
    ToIndexFileConverter converter =
        new ToIndexFileConverter(
            ImportContext.of(null, null), iu.getCompilationUnits(), scene, annotationDefs);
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
   * that an annotation instantiates. The meta-annotation comes from the interface's definition in
   * the input JAIF file if there is one, and otherwise from the interface itself, loaded
   * reflectively.
   *
   * @param expr an annotation
   * @return the element types in the {@code @Target} meta-annotation of {@code expr}'s annotation
   *     interface, or null if that interface has neither a definition with a {@code @Target} nor a
   *     loadable and readable class with a {@code @Target}, if {@code expr}'s name denotes a type
   *     parameter, or if the type that {@code expr}'s name denotes cannot be determined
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
    MemberName resolved;
    boolean undetermined = false;
    // The binary name of an unreadable top-level class that `name`, as a fully qualified name,
    // denotes, or null.
    String unreadableName = null;
    try {
      resolved = classBinaryNameOrThrow(expr, declaration, name, identifiers);
    } catch (UndeterminedNameException e) {
      resolved = null;
      undetermined = true;
      // A resolution can also fail at an unreadable class that the name does not denote, such as a
      // supertype whose member types are searched, so use only the class that the name itself
      // names.
      if (name.equals(e.unreadableName)) {
        unreadableName = e.unreadableName;
      }
    }
    if (resolved == null) {
      CompilationUnit cu = expr.findCompilationUnit().orElse(null);
      if (isBoundBySingleImport(name, cu)) {
        // The import determines what `name` denotes, even if the input JAIF file does not define
        // it. A single-static-import might import only members that are not types, but an
        // annotation interface with the same simple name as such a member is unlikely.  The
        // exact definition of the imported annotation interface supplies its targets, even if its
        // class file cannot be read.  A type in scope, however, shadows the import.
        return declaration == null
            ? getTargetsFromDefinition(singleImportJaifDefinition(name, cu))
            : null;
      }
      if (undetermined) {
        if (unreadableName != null && isJaifDefined(unreadableName)) {
          // `name` is the fully qualified name of a top-level class whose class file cannot be
          // read.  The exact definition of that class supplies its targets.
          return getTargetsFromDefinition(annotationDefs.get(unreadableName));
        }
        // `name` might denote a type, such as an inherited member type, other than the one that a
        // definition with the same simple name defines.  The caller treats the annotation as a
        // declaration annotation.
        return null;
      }
      // No type in scope, no import, and no type in the current package has the name `name`, so
      // `name` denotes no definition of an annotation interface in another package, even one that
      // `annotationDefs` maps by the simple name `name`.  Use only a definition whose binary name
      // is `name` itself.  A simple name in a named package cannot denote a type in the unnamed
      // package (JLS 7.4.2).
      return isJaifDefined(name) && (identifiers.length > 1 || importPackage(cu).isEmpty())
          ? getTargetsFromDefinition(annotationDefs.get(name))
          : null;
    }
    String binaryName = resolved.binaryName();
    Class<?> annoClass;
    try {
      annoClass = loadClass(binaryName);
    } catch (ClassFormatError e) {
      // The class file of the annotation interface cannot be read, such as because its version is
      // too new for this JVM.  Unless the input JAIF file defines its targets, they are unknown, so
      // the caller treats the annotation as a declaration annotation.
      annoClass = null;
    }
    if (isKnownWrongGuess(resolved)
        || stubContradictsGuess(resolved)
        || (annoClass != null
            && isKnownNotSimpleName(annoClass, identifiers[identifiers.length - 1]))) {
      // The type that has the binary name `binaryName` is unrelated to `name`.  `binaryName` is a
      // guess, made after an identifier for which no member type is known, or is that of a member
      // type that cannot be loaded.  A definition of `binaryName` in the input JAIF file is that of
      // the unrelated type, even if that type cannot be loaded.  The targets of the annotation
      // interface that `name` denotes are unknown, so the caller treats the annotation as a
      // declaration annotation.  A guess still serves in a descriptor.  This result depends on the
      // name as written, not only on `binaryName`, so the cache does not hold it.
      return null;
    }
    // `annotationDefs` also maps an unambiguous simple name to its definition, which might be the
    // definition of a different annotation interface than the one named `binaryName`.
    List<ElementType> definedTargets =
        isJaifDefined(binaryName) ? getTargetsFromDefinition(annotationDefs.get(binaryName)) : null;
    if (resolved.unloadable()) {
      // `name` denotes a member type that cannot be loaded, so only a definition in the input JAIF
      // file supplies its targets.  A class with its binary name that can be loaded is unrelated,
      // such as a top-level class whose name contains `$`.  If there is no definition, the caller
      // treats the annotation as a declaration annotation.  The cache does not hold this result,
      // because another reference with the same binary name, such as one that names that unrelated
      // class, inspects the targets of that class.
      return definedTargets;
    }
    if (getTargetsCache.containsKey(binaryName)) {
      return getTargetsCache.get(binaryName);
    }
    List<ElementType> result = definedTargets;
    if (result == null) {
      Target target = annoClass == null ? null : annoClass.getAnnotation(Target.class);
      result = target == null ? null : Arrays.asList(target.value());
    }
    getTargetsCache.put(binaryName, result);
    return result;
  }

  /**
   * Returns the element types in the {@code @Target} meta-annotation of an annotation interface's
   * definition in the input JAIF file.
   *
   * @param def an annotation interface's definition in the input JAIF file, or null
   * @return the element types in the {@code @Target} meta-annotation of {@code def}, or null if
   *     {@code def} is null or has no {@code @Target} whose value is an array of element types
   */
  private static @Nullable List<ElementType> getTargetsFromDefinition(@Nullable AnnotationDef def) {
    if (def == null) {
      return null;
    }
    // `AnnotationDef.targets()` recognizes only the built-in definition of `@Target`, not one that
    // the input JAIF file defines explicitly, so find the meta-annotation by its name.
    List<?> targetNames = null;
    for (Annotation metaAnno : def.tlAnnotationsHere) {
      if (metaAnno.def().name.equals("java.lang.annotation.Target")
          && metaAnno.getFieldValue("value") instanceof List<?> value) {
        targetNames = value;
        break;
      }
    }
    if (targetNames == null) {
      return null;
    }
    List<ElementType> result = new ArrayList<>(targetNames.size());
    for (Object targetObject : targetNames) {
      if (!(targetObject instanceof String targetName)) {
        // The value is not an array of element types, so the targets are unknown.
        return null;
      }
      // An element type may be written qualified, as in `ElementType.TYPE_USE`.
      String simpleName = targetName.substring(targetName.lastIndexOf('.') + 1);
      try {
        result.add(ElementType.valueOf(simpleName));
      } catch (IllegalArgumentException e) {
        // An element type that this JDK does not define cannot be one that this class checks for.
      }
    }
    return result;
  }

  /**
   * Returns true if a single-type import or a single-static-import of a compilation unit binds the
   * first identifier of a name.
   *
   * @param name a possibly qualified name, as written in the stub file
   * @param cu the compilation unit in which {@code name} is written, or null if it is not in any
   *     compilation unit
   * @return true if a single-type import or a single-static-import of {@code cu} binds the first
   *     identifier of {@code name}
   */
  private boolean isBoundBySingleImport(
      @FullyQualifiedName String name, @Nullable CompilationUnit cu) {
    ImportContext context = importContext(cu);
    for (String declName : context.singleTypeImports()) {
      if (mergeImport(declName, name) != null) {
        return true;
      }
    }
    for (String declName : context.singleStaticImports()) {
      if (mergeImport(declName, name) != null) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the definition, in the input JAIF file, of the annotation interface that a name denotes
   * via a single-type import or a single-static-import of a compilation unit, without loading any
   * class. Only a definition whose binary name is that of the imported type, possibly followed by
   * member types that the later identifiers of the name name, is a candidate; a definition that the
   * input JAIF file maps only by its simple name is not.
   *
   * @param name a possibly qualified name, as written in the stub file
   * @param cu the compilation unit in which {@code name} is written, or null if it is not in any
   *     compilation unit
   * @return the definition of the annotation interface that {@code name} denotes via a single
   *     import, or null if there is none
   */
  private @Nullable AnnotationDef singleImportJaifDefinition(
      @FullyQualifiedName String name, @Nullable CompilationUnit cu) {
    ImportContext context = importContext(cu);
    for (String declName : context.singleTypeImports()) {
      String fqName = mergeImport(declName, name);
      if (fqName != null) {
        // A single-type import that binds `name` determines the type that it denotes.
        return exactJaifDefinition(identifiers(fqName), identifiers(declName).length);
      }
    }
    for (String declName : context.singleStaticImports()) {
      String fqName = mergeImport(declName, name);
      if (fqName != null) {
        // A single-static-import imports a member of the type that qualifies the imported name.
        AnnotationDef def =
            exactJaifDefinition(identifiers(fqName), identifiers(declName).length - 1);
        if (def != null) {
          return def;
        }
      }
    }
    return null;
  }

  /**
   * Returns the definition, in the input JAIF file, of the annotation interface that {@code
   * identifiers} names. A fully qualified name does not indicate which of its identifiers name
   * packages and which name enclosing types, so this method tries each possibility, starting with
   * the one that has the fewest enclosing types, as {@link #loadClassBinaryName} does. It skips a
   * definition if the stub file or a class file contradicts the nesting that the definition's
   * binary name suggests, as {@link #stubContradictsMemberChain} and {@link #isPossibleMemberChain}
   * determine, such as that of a top-level annotation interface {@code q.Outer$A} for the name
   * {@code q.Outer.A}.
   *
   * @param identifiers the fully qualified name of a type, split at its {@code .} separators
   * @param maxStart the index of the first element of {@code identifiers} that is known to name a
   *     member type, or the length of {@code identifiers} if none is
   * @return the definition of the annotation interface that {@code identifiers} names, or null if
   *     the input JAIF file defines none
   */
  private @Nullable AnnotationDef exactJaifDefinition(
      @Identifier String[] identifiers, int maxStart) {
    // The first `start` identifiers name a package and a top-level type, and the others name member
    // types.
    for (int start = maxStart; start > 0; start--) {
      String outermost = String.join(".", Arrays.copyOf(identifiers, start));
      String binaryName =
          start == identifiers.length
              ? outermost
              : memberBinaryNameGuess(outermost, identifiers, start);
      if (isJaifDefined(binaryName)
          && !stubContradictsMemberChain(outermost, identifiers, start)
          && isPossibleMemberChain(outermost, identifiers, start)) {
        return annotationDefs.get(binaryName);
      }
    }
    return null;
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
            String name;
            try {
              MemberName resolved =
                  classBinaryNameOrThrow(type, declaration, typeName, identifiers);
              name =
                  resolved == null
                      ? unresolvedBinaryName(typeName, type.findCompilationUnit().orElse(null))
                      : resolved.binaryName();
            } catch (UndeterminedNameException e) {
              // A type that the name might denote exists but cannot be examined.  A guess could be
              // the binary name of a different type, so leave the name as it is written.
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
   * @param declaration the type that the first element of {@code identifiers} denotes, as {@link
   *     #enclosingDeclaration} returns it, {@link UndeterminedMemberType#INSTANCE} if that cannot
   *     be determined, or null if it denotes no type in scope; not a type parameter
   * @param name a type name as written in Java source, not necessarily fully qualified, such as
   *     {@code Entry}, {@code Map.Entry}, or {@code java.util.Map.Entry}
   * @param identifiers {@code name}, split at its {@code .} separators
   * @return the binary name of the class that {@code name} denotes, and whether that class is a
   *     member type that cannot be loaded, as for {@link #memberName}; or null if it is not found
   * @throws UndeterminedNameException if the type that {@code name} denotes, or whether it denotes
   *     one, cannot be determined
   */
  private @Nullable MemberName classBinaryNameOrThrow(
      Node node,
      @Nullable Object declaration,
      @FullyQualifiedName String name,
      @Identifier String[] identifiers) {
    if (declaration instanceof UndeterminedMemberType) {
      // An enclosing type might inherit a member type that `name` denotes, so an import or a type
      // in an outer scope might not be the type that `name` denotes.
      throw new UndeterminedNameException();
    }
    CompilationUnit cu = node.findCompilationUnit().orElse(null);
    // If whether an identifier names a member type cannot be determined, then this throws:
    // `declaration` is the type that the first identifier denotes, so an import or a type in an
    // outer scope is not the type that `name` denotes.
    MemberName result = memberChainBinaryName(declaration, identifiers, importPackage(cu), cu);
    return result != null ? result : resolve(name, cu);
  }

  /**
   * Returns the binary name of the type that {@code identifiers} names, where {@code first} is the
   * type that the first element of {@code identifiers} names. Each remaining identifier names a
   * member type, as for {@link #memberName} and {@link #classMemberBinaryName}.
   *
   * @param first the type that the first element of {@code identifiers} names: a {@link
   *     TypeDeclaration} of the stub file, a {@link Class} on the classpath, an {@link
   *     UnloadableMemberType}, a {@link JaifMemberType}, or null
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param usePackage the package in which the name is written, as for {@link
   *     #classMemberBinaryName}
   * @param cu the stub file's compilation unit in which the name is written, as for {@link
   *     #classMemberBinaryName}, or null
   * @return the binary name of the type that {@code identifiers} names, and whether that type is a
   *     member type that cannot be loaded, as for {@link #memberName}; or null if {@code first} is
   *     null
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable MemberName memberChainBinaryName(
      @Nullable Object first,
      @Identifier String[] identifiers,
      @Nullable String usePackage,
      @Nullable CompilationUnit cu) {
    if (first instanceof TypeDeclaration<?> typeDecl) {
      return memberName(typeDecl, identifiers, 1, usePackage);
    } else if (first instanceof Class<?> clazz) {
      return classMemberBinaryName(clazz, identifiers, 1, usePackage, cu);
    } else if (first instanceof UnloadableMemberType unloadable) {
      return unloadableMemberChainBinaryName(unloadable, identifiers, 1, usePackage, cu);
    } else if (first instanceof JaifMemberType jaifMember) {
      // The input JAIF file defines no member types of an annotation interface, so treat each
      // remaining identifier as the name of a member type.
      return identifiers.length == 1
          ? new MemberName(jaifMember.binaryName(), jaifMember.unloadable())
          : guessedMemberName(jaifMember.binaryName(), identifiers, 1);
    }
    return null;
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
   * names no member type.
   *
   * @param cu the stub file's compilation unit in which the name is written
   * @param fqName a fully qualified type name
   * @return the binary name of the type that {@code fqName} names, and whether that type is a
   *     member type that cannot be loaded, as for {@link #memberName}; or null if no prefix of
   *     {@code fqName} is the fully qualified name of a top-level type that the stub file declares
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable MemberName declaredInStubFile(
      CompilationUnit cu, @FullyQualifiedName String fqName) {
    return declaredInStubFile(cu, fqName, true);
  }

  /**
   * If the stub file, in any of its compilation units, declares a top-level type whose fully
   * qualified name is {@code fqName} or is a prefix of {@code fqName} that a {@code .} follows,
   * returns the binary name of the type that {@code fqName} names; otherwise returns null.
   *
   * @param cu the stub file's compilation unit in which the name is written
   * @param fqName a fully qualified type name
   * @param guess what to return if a later identifier of {@code fqName} names no member type: true
   *     to return a guess at the binary name, as for {@link #declaredInPackage}, or false to return
   *     null
   * @return the binary name of the type that {@code fqName} names, and whether that type is a
   *     member type that cannot be loaded, as for {@link #memberName}; or null if no prefix of
   *     {@code fqName} is the fully qualified name of a top-level type that the stub file declares,
   *     or if {@code guess} is false and an identifier names no member type
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  @SuppressWarnings("signature") // the parts of a fully qualified name before and after a dot
  private @Nullable MemberName declaredInStubFile(
      CompilationUnit cu, @FullyQualifiedName String fqName, boolean guess) {
    // A fully qualified name does not indicate which of its identifiers name packages and which
    // name types.  As in Java (JLS 6.5.5.2), the shortest prefix of `fqName` that is a package and
    // that is followed by a top-level type of that package determines the type.
    if (importContext(cu).pkgName() == null) {
      MemberName result = declaredInPackage(cu, null, fqName, guess);
      if (result != null) {
        return result;
      }
    }
    for (int dot = fqName.indexOf('.'); dot != -1; dot = fqName.indexOf('.', dot + 1)) {
      MemberName result =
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
   * <p>If {@code guess} is true, then the result is non-null even if a later identifier of {@code
   * relativeName} names no member type. For example, if {@code pkg} is {@code p} and {@code
   * relativeName} is {@code B.Missing}, and the stub file declares a class {@code B} in package
   * {@code p} that neither declares nor inherits a member type {@code Missing}, then the result is
   * {@code p.B$Missing}.
   *
   * @param cu the stub file's compilation unit in which the name is written
   * @param pkg a package name, or null for the unnamed package
   * @param relativeName a type name relative to {@code pkg}
   * @param guess true to return a guess if a later identifier of {@code relativeName} names no
   *     member type, or false to return null
   * @return the binary name of the type that {@code relativeName} names, and whether that type is a
   *     member type that cannot be loaded, as for {@link #memberName}; or null if the stub file
   *     declares, in {@code pkg}, no top-level type whose simple name is the first identifier of
   *     {@code relativeName}, or if {@code guess} is false and an identifier names no member type
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable MemberName declaredInPackage(
      CompilationUnit cu,
      @Nullable @DotSeparatedIdentifiers String pkg,
      @FullyQualifiedName String relativeName,
      boolean guess) {
    @Identifier String[] identifiers = identifiers(relativeName);
    TypeDeclaration<?> topLevel = stubTopLevelType(cu, pkg, identifiers[0]);
    if (topLevel == null) {
      return null;
    }
    return guess
        ? memberName(topLevel, identifiers, 1, importPackage(cu))
        : memberFoundBinaryName(topLevel, identifiers, 1, importPackage(cu));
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
        return stubMemberDeclaration(topLevel, identifiers, importPackage(cu));
      }
    }
    for (int dot = fqName.indexOf('.'); dot != -1; dot = fqName.indexOf('.', dot + 1)) {
      @Identifier String[] identifiers = identifiers(fqName.substring(dot + 1));
      TypeDeclaration<?> topLevel = stubTopLevelType(cu, fqName.substring(0, dot), identifiers[0]);
      if (topLevel != null) {
        return stubMemberDeclaration(topLevel, identifiers, importPackage(cu));
      }
    }
    return null;
  }

  /**
   * Returns the type declaration of the stub file that {@code identifiers} names, where {@code
   * topLevel} is the type that its first element names. Each later identifier names a member type,
   * declared or inherited, as for {@link #memberType}. If an identifier names a class on the
   * classpath that the stub file also declares, this method uses the stub file's declaration.
   *
   * @param topLevel the type declaration that the first element of {@code identifiers} names
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param usePackage the package in which the name is written, as for {@link #memberName}
   * @return the type declaration that {@code identifiers} names, or null if an identifier names no
   *     member type or if the stub file does not declare the type that {@code identifiers} names
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable TypeDeclaration<?> stubMemberDeclaration(
      TypeDeclaration<?> topLevel, @Identifier String[] identifiers, @Nullable String usePackage) {
    CompilationUnit cu = topLevel.findCompilationUnit().orElse(null);
    // The type that the identifiers so far name:  a TypeDeclaration, or a Class that the stub file
    // does not declare.
    Object type = topLevel;
    for (int i = 1; i < identifiers.length; i++) {
      Object nestedType;
      if (type instanceof TypeDeclaration<?> declaration) {
        // A member type that only the classpath counterpart of `declaration` declares hides the
        // inherited ones, so do not search only the stub file's declarations.
        nestedType = memberType(declaration, identifiers[i], usePackage);
      } else {
        nestedType = classMemberType((Class<?>) type, identifiers[i], usePackage, cu);
      }
      if (nestedType instanceof UndeterminedMemberType) {
        if (type instanceof TypeDeclaration<?> declaration
            && isMemberTypeOfUnlinkableClass(declaration, identifiers[i])) {
          // As in `memberName`, the name denotes a class that the stub file does not declare.
          return null;
        }
        throw new UndeterminedNameException();
      } else if (nestedType instanceof Class<?> nestedClass) {
        // The stub file might declare the member type, even though the search reached it via a type
        // that is only on the classpath.
        TypeDeclaration<?> stubDecl = stubDeclarationOfClass(cu, nestedClass);
        type = stubDecl != null ? stubDecl : nestedClass;
      } else if (nestedType instanceof TypeDeclaration<?>) {
        type = nestedType;
      } else {
        // There is no such member type, or neither the stub file nor a loadable class declares it.
        return null;
      }
    }
    return type instanceof TypeDeclaration<?> result ? result : null;
  }

  /**
   * Returns the stub file's declaration of the given class on the classpath. A stub declaration
   * that merely has the class's binary name, such as a top-level type {@code p.I$M} for a member
   * type {@code p.I.M}, is not a declaration of the class.
   *
   * @param cu the compilation unit of the stub file in which to seek the stub declaration first, as
   *     for {@link #stubDeclarationOfBinaryName(CompilationUnit, String)}, or null
   * @param clazz a class on the classpath that is not an array
   * @return the stub file's declaration of {@code clazz}, or null if there is none
   */
  private @Nullable TypeDeclaration<?> stubDeclarationOfClass(
      @Nullable CompilationUnit cu, Class<?> clazz) {
    @SuppressWarnings("signature") // the name of a non-array class
    @BinaryName String binaryName = clazz.getName();
    return stubDeclarationOfBinaryName(cu, binaryName, decl -> classpathClass(decl) == clazz);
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
   * Returns the type that the first element of {@code identifiers} names in the innermost scope,
   * enclosing {@code node}, that contains it. The scopes searched are those of the declarations
   * that enclose {@code node} and of its compilation unit's top-level types. A class's scope
   * contains the member types that it inherits from its supertypes. Once the first identifier names
   * a type, the caller resolves the remaining identifiers within that type, without searching outer
   * scopes.
   *
   * @param node a node in the stub file's AST
   * @param identifiers a type name that has been split at its {@code .} separators
   * @return the type that the first element of {@code identifiers} names, as {@link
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
   * Returns the type that the first element of {@code identifiers} names among the types that
   * {@code n} itself puts in scope: its type parameters, its member types (declared or inherited),
   * or (for a compilation unit) its top-level types. A type parameter is considered only if {@code
   * identifiers} has one element, because a type parameter has no member types.
   *
   * @param n a node in the stub file's AST
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param typeParamsInScope whether the type parameters of {@code n} are in scope; false if the
   *     name is written in the modifiers of {@code n}
   * @param memberTypesInScope whether the member types of {@code n}, if it is a type declaration,
   *     are in scope, including the ones that it inherits from its supertypes; false if the name is
   *     written in the header of {@code n} rather than its body
   * @return the type that the first element of {@code identifiers} names: a {@link TypeParameter}
   *     of the stub file, a member type (declared or inherited) of {@code n} as {@link #memberType}
   *     returns it, a top-level type as {@link #topLevelType} returns it, or null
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
      // A type's members include the member types that it inherits (JLS 8.5), which shadow
      // types in outer scopes and imports (JLS 6.4.1).  The scope of a member type includes the
      // body of every type that inherits it (JLS 6.3), so search the inherited member types before
      // leaving the body of `typeDecl`.
      return memberType(typeDecl, identifiers[0], null);
    } else if (n instanceof CompilationUnit compilationUnit) {
      return topLevelType(compilationUnit, identifiers[0]);
    }
    return null;
  }

  /**
   * Returns the member type named {@code identifier} that {@code declaration} declares or inherits.
   * A member type that the stub file declares takes precedence. A stub file often omits some member
   * types of a type that is on the classpath, so a member type that the classpath class with the
   * same binary name declares comes next, and then a member annotation interface that the input
   * JAIF file defines. A declared member type hides every inherited member type of the same name
   * (JLS 8.5), so inherited member types come last.
   *
   * @param declaration a type declaration in the stub file
   * @param identifier the simple name of a member type
   * @param usePackage the package in which the name of the member type is written, or null not to
   *     check whether an inherited member type is accessible there, as for {@link
   *     #inheritedMemberType}. A simple name that a scope contains needs no check, because a member
   *     type that a type inherits into the scope is accessible there.
   * @return the member type: a {@link TypeDeclaration} if the stub file declares it, a {@link
   *     Class} if it is on the classpath, an {@link UnloadableMemberType} if the classpath class
   *     with the same binary name as {@code declaration} declares it but it cannot be loaded, a
   *     {@link JaifMemberType} if only the input JAIF file defines it, null if there is none, or
   *     {@link UndeterminedMemberType#INSTANCE} if it cannot be determined
   */
  private @Nullable Object memberType(
      TypeDeclaration<?> declaration, @Identifier String identifier, @Nullable String usePackage) {
    return memberType(declaration, identifier, usePackage, false);
  }

  /**
   * Returns the member type named {@code identifier} that {@code declaration} declares or inherits,
   * as {@link #memberType(TypeDeclaration, String, String)} does. If {@code staticOnly} is true,
   * then an inherited member type that is not static is skipped, as for {@link
   * #inheritedMemberType(TypeDeclaration, String, boolean, String, boolean)}. A member type that
   * {@code declaration} declares is the result even if it is not static.
   *
   * @param declaration a type declaration in the stub file
   * @param identifier the simple name of a member type
   * @param usePackage the package in which the name of the member type is written, or null, as for
   *     {@link #memberType(TypeDeclaration, String, String)}
   * @param staticOnly true to skip an inherited member type that is not static, as for a static
   *     import, which imports only static members (JLS 7.5.3, 7.5.4)
   * @return the member type, as for {@link #memberType(TypeDeclaration, String, String)}
   */
  private @Nullable Object memberType(
      TypeDeclaration<?> declaration,
      @Identifier String identifier,
      @Nullable String usePackage,
      boolean staticOnly) {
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
      return new UnloadableMemberType(binaryName, e.accessFlags);
    }
    // A member annotation interface that the input JAIF file defines hides every inherited member
    // type of the same name.
    JaifMemberType jaifMember = jaifMemberType(qualifiedStubBinaryName(declaration), identifier);
    if (jaifMember != null) {
      return jaifMember;
    }
    Object inherited = inheritedMemberType(declaration, identifier, false, usePackage, staticOnly);
    if (inherited instanceof SkippedUnlinkableSupertype) {
      return null;
    }
    return undeterminedIfUnlinkable(declaration, inherited);
  }

  /**
   * Returns {@code inherited}, or {@link UndeterminedMemberType#INSTANCE} if the classpath
   * counterpart of {@code declaration} cannot be linked and so might declare a member type that
   * hides {@code inherited}. The caller has already called {@link #classpathDeclaredMemberType} on
   * {@code declaration}.
   *
   * @param declaration a type declaration in the stub file
   * @param inherited the member type that {@code declaration} inherits, as {@link
   *     #inheritedMemberType} returns it, or null if there is none
   * @return {@code inherited}, or {@link UndeterminedMemberType#INSTANCE} if {@code inherited} is
   *     non-null and might be hidden
   */
  private @Nullable Object undeterminedIfUnlinkable(
      TypeDeclaration<?> declaration, @Nullable Object inherited) {
    return inherited != null && unlinkableClasspathClasses.contains(declaration)
        ? UndeterminedMemberType.INSTANCE
        : inherited;
  }

  /**
   * A member type that a class on the classpath, such as the classpath class with the same binary
   * name as a type declaration of the stub file, declares, but that cannot be loaded because a
   * class that it depends on, such as its superclass, is not on the classpath. Like every declared
   * member type, it shadows the types of the same name in enclosing scopes (JLS 6.4.1).
   *
   * <p>An unloadable member type that a type declaration of the stub file would inherit from a
   * supertype is not represented by this record. Without loading the member type, {@link
   * #inheritedMemberType} cannot determine its access modifiers, and so cannot determine whether it
   * is inherited. {@link #inheritedMemberType} therefore yields {@link
   * UndeterminedMemberType#INSTANCE}, so that the name is not resolved to a member type of another
   * supertype nor to a type in an enclosing scope.
   *
   * @param binaryName the binary name of the member type, such as {@code p.C$N}
   * @param accessFlags the access flags of the member type, from the InnerClasses attribute of the
   *     class file of the class that declares it, or null if they are unknown
   */
  private record UnloadableMemberType(
      @BinaryName String binaryName, @Nullable Integer accessFlags) {}

  /**
   * A member annotation interface that the input JAIF file defines as a member of a type, such as
   * {@code q.Sub$A} for a member {@code A} of {@code q.Sub}, but that neither the stub file nor the
   * classpath declares. Like every declared member type, it hides the member types of the same name
   * in the supertypes of the type that declares it (JLS 8.5). An annotation interface is implicitly
   * static, and the JAIF file does not record its accessibility, so it is treated as public.
   *
   * @param binaryName the binary name of the annotation interface, such as {@code q.Sub$A}
   * @param unloadable true if a class on the classpath does declare the member type, but it cannot
   *     be loaded, as for {@link MemberName}; only {@link #unloadableStaticMemberType} yields such
   *     a member type
   */
  private record JaifMemberType(@BinaryName String binaryName, boolean unloadable) {}

  /**
   * Returns the member annotation interface named {@code identifier} that the input JAIF file
   * defines as a member of the type whose binary name is {@code ownerBinaryName}. The caller checks
   * first that neither the stub file nor the classpath declares such a member type.
   *
   * @param ownerBinaryName the binary name of a type
   * @param identifier the simple name of a member type
   * @return the member annotation interface, or null if the input JAIF file defines none
   */
  private @Nullable JaifMemberType jaifMemberType(
      String ownerBinaryName, @Identifier String identifier) {
    @SuppressWarnings("signature") // a binary name, `$`, and an identifier
    @BinaryName String binaryName = ownerBinaryName + "$" + identifier;
    return isJaifMember(ownerBinaryName, new @Identifier String[] {identifier}, 0)
        ? new JaifMemberType(binaryName, false)
        : null;
  }

  /**
   * Returns true if the input JAIF file defines an annotation interface whose binary name is {@code
   * ownerBinaryName} followed by the elements of {@code identifiers} from index {@code start} on,
   * each preceded by {@code $}, and neither the stub file nor a class on the classpath contradicts
   * that the annotation interface is that member type of the type named {@code ownerBinaryName}. A
   * stub declaration with that binary name (see {@link #stubContradictsMemberChain}), or a class
   * with that binary name that can be loaded, contradicts it unless the declaration or class is
   * that member type: it might be a top-level type whose name contains {@code $}. The caller checks
   * first that neither the stub file nor the classpath declares the member type that {@code
   * identifiers[start]} names.
   *
   * @param ownerBinaryName the binary name of a type
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that names a member type of
   *     the type named {@code ownerBinaryName}; less than {@code identifiers.length}
   * @return true if the input JAIF file defines the member type and neither the stub file nor a
   *     class on the classpath contradicts it
   */
  private boolean isJaifMember(
      String ownerBinaryName, @Identifier String[] identifiers, int start) {
    @BinaryName String binaryName = memberBinaryNameGuess(ownerBinaryName, identifiers, start);
    if (!isJaifDefined(binaryName)
        || stubContradictsMemberChain(ownerBinaryName, identifiers, start)) {
      return false;
    }
    Class<?> loaded;
    try {
      loaded = loadClass(binaryName);
    } catch (ClassFormatError e) {
      // The class file cannot be read, so it does not contradict the JAIF file.
      return true;
    }
    if (loaded == null) {
      // A class file that cannot be loaded can still record, in its InnerClasses attribute, that it
      // is not that member type, such as a top-level class whose name contains `$`.
      return isPossibleMemberChain(ownerBinaryName, identifiers, start);
    }
    try {
      Class<?> c = loaded;
      for (int i = identifiers.length - 1; i >= start; i--) {
        if (c == null || !c.getSimpleName().equals(identifiers[i])) {
          return false;
        }
        c = c.getDeclaringClass();
      }
      return c != null && c.getName().equals(ownerBinaryName);
    } catch (LinkageError | SecurityException e) {
      // How the class is nested cannot be determined, so it does not contradict the JAIF file.
      return true;
    }
  }

  /**
   * Returns true if the stub file declares a type whose binary name is {@code ownerBinaryName}
   * followed by some of the elements of {@code identifiers} from index {@code start} on, each
   * preceded by {@code $}, but declares no member type that those identifiers name. For example, a
   * top-level type {@code q.Outer$A} contradicts that {@code q.Outer$A} is the binary name of a
   * member type {@code A} of {@code q.Outer}. This method does not consider types in the unnamed
   * package.
   *
   * @param ownerBinaryName the binary name of a type
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that names a member type of
   *     the type named {@code ownerBinaryName}
   * @return true if a stub declaration is known not to be that of the member type that its binary
   *     name suggests
   */
  @SuppressWarnings("signature") // a binary name, `$`, and an identifier
  private boolean stubContradictsMemberChain(
      String ownerBinaryName, @Identifier String[] identifiers, int start) {
    CompilationUnit noUnit = null;
    @BinaryName String binaryName = ownerBinaryName;
    for (int i = start; i < identifiers.length; i++) {
      String simpleName = identifiers[i];
      binaryName = binaryName + "$" + simpleName;
      // The simple name of a type with this binary name is `simpleName` only if the type is a
      // member of the type that the preceding part of the binary name names.
      if (stubDeclarationOfBinaryName(noUnit, binaryName) != null
          && stubDeclarationOfBinaryName(
                  noUnit, binaryName, decl -> decl.getNameAsString().equals(simpleName))
              == null) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if a binary name is a guess, and the stub file shows that the guess is wrong, as
   * {@link #stubContradictsMemberChain} determines. For example, the guess {@code q.Outer$A} for
   * {@code q.Outer.A} is wrong if the stub file declares a top-level type {@code q.Outer$A}. {@link
   * #isKnownWrongGuess} consults class files instead.
   *
   * @param name the binary name of a type
   * @return true if {@code name} is a guess that the stub file contradicts; false if it is not a
   *     guess or if no stub declaration contradicts it
   */
  private boolean stubContradictsGuess(MemberName name) {
    @Identifier String[] guessed = name.guessedIdentifiers().toArray(new @Identifier String[0]);
    int suffixLength = 0;
    for (String identifier : guessed) {
      suffixLength += 1 + identifier.length();
    }
    String binaryName = name.binaryName();
    String ownerName = binaryName.substring(0, binaryName.length() - suffixLength);
    return stubContradictsMemberChain(ownerName, guessed, 0);
  }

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
   *     that the {@linkplain #ToIndexFileConverter(PackageDeclaration, List, AScene, Map) public
   *     constructor} received and not to consider the types that the stub file declares
   * @return binary name of class that {@code className} identifies in the current context, and
   *     whether that class is a member type that cannot be loaded, as for {@link #memberName}; or
   *     null if resolution fails
   * @throws UndeterminedNameException if the type that {@code className} names, or whether it names
   *     one, cannot be determined
   */
  private @Nullable MemberName resolve(
      @FullyQualifiedName String className, @Nullable CompilationUnit cu) {
    // A null compilation unit means a detached node, which is rare, so the cache omits it.
    if (cu == null) {
      return resolveUncachedOrThrow(className, null);
    }
    Map<@FullyQualifiedName String, Cached<@Nullable MemberName>> cache =
        resolveCache.computeIfAbsent(cu, cu2 -> new HashMap<>());
    // Within a search for an inherited member type, reuse a cached result only if cyclic
    // inheritance would not cut a fresh resolution short at a type whose search is in progress.
    Cached<@Nullable MemberName> cached = cache.get(className);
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
      return resolveUncachedOrThrow(className, cu);
    }
    boolean outerSearchCut = inheritanceCycleCut;
    inheritanceCycleCut = false;
    Set<Visited> enclosingVisited = inheritanceVisited;
    Set<Visited> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    inheritanceVisited = visited;
    Visited node = null;
    try {
      // An undetermined result propagates as an exception, so the cache omits it.
      MemberName result = resolveUncachedOrThrow(className, cu);
      node = Visited.of(null, visited);
      if (!inheritanceCycleCut) {
        cache.put(className, new Cached<>(result, node));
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
   *     that the {@linkplain #ToIndexFileConverter(PackageDeclaration, List, AScene, Map) public
   *     constructor} received and not to consider the types that the stub file declares
   * @return binary name of class that {@code className} identifies in the current context, and
   *     whether that class is a member type that cannot be loaded, as for {@link #memberName}; or
   *     null if resolution fails
   * @throws UndeterminedNameException if the type that {@code className} names, or whether it names
   *     one, cannot be determined, such as because the class file of a class that the name might
   *     denote cannot be read
   */
  private @Nullable MemberName resolveUncachedOrThrow(
      @FullyQualifiedName String className, @Nullable CompilationUnit cu) {
    try {
      return resolveInContext(className, cu);
    } catch (ClassFormatError e) {
      // A class that the name might denote exists, but its class file cannot be read, such as
      // because its version is too new for this JVM.  The name might denote that class, so a later
      // scope or import must not supply the name.  Do not abort the conversion either.
      throw new UndeterminedNameException();
    }
  }

  /**
   * Returns the binary name of the class with the given name, without consulting the cache, as
   * {@link #resolveUncachedOrThrow} does.
   *
   * @param className a type name as written in Java source, not necessarily fully qualified
   * @param cu the stub file's compilation unit in which {@code className} is written, or null for a
   *     detached node, as for {@link #resolveUncachedOrThrow}
   * @return binary name of class that {@code className} identifies in the current context, and
   *     whether that class is a member type that cannot be loaded, as for {@link #memberName}; or
   *     null if resolution fails
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   * @throws ClassFormatError if the class file of a class that {@code className} might denote
   *     cannot be read
   */
  private @Nullable MemberName resolveInContext(
      @FullyQualifiedName String className, @Nullable CompilationUnit cu) {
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
        // The import determines the type that `className` refers to, even if that type cannot be
        // loaded, so do not look further.  If it cannot be loaded, `unresolvedBinaryName` uses
        // the import.
        return classBinaryName(qualifiedName, cu);
      }
    }
    @Identifier String[] identifiers = identifiers(className);
    for (String declName : context.singleStaticImports()) {
      // A single-static-import shadows the same declarations that a single-type import does.  It
      // binds `className` only if it imports a static member type, declared or inherited, so
      // continue if there is none.  For example, an import of a static field does not shadow a
      // type of the same name.
      int lastDot = declName.lastIndexOf('.');
      if (lastDot > 0 && identifiers[0].equals(declName.substring(lastDot + 1))) {
        MemberName binaryName =
            staticImportBinaryName(declName.substring(0, lastDot), identifiers, cu);
        if (binaryName != null) {
          return binaryName;
        }
      }
    }
    if (cuPkgName != null) {
      // The first identifier of `className` names a type in the current package, not a
      // subpackage, so every later identifier names a member type.  Therefore, search only the
      // stub file's declarations in the current package itself.
      MemberName declared = (cu == null) ? null : declaredInPackage(cu, cuPkgName, className, true);
      if (declared != null) {
        return declared;
      }
      // Interpret the later identifiers as member types only if the first identifier names a
      // top-level type of the current package.  Otherwise, a name such as `p.Foo` could denote a
      // top-level class `p$Foo` whose name contains `$`.  Replacing each `.` by `$` could yield an
      // unrelated top-level class whose name contains `$`, or the wrong binary name of an inherited
      // member type.
      int firstDot = className.indexOf('.');
      @SuppressWarnings("signature") // a top-level type in a package
      @BinaryName String firstName =
          cuPkgName + "." + (firstDot < 0 ? className : className.substring(0, firstDot));
      @SuppressWarnings("signature") // a type in a package, followed by its member types
      @BinaryName String binaryName = cuPkgName + "." + className.replace('.', '$');
      Class<?> firstClass;
      ClassFormatError unreadableFirst = null;
      try {
        firstClass = loadClass(firstName);
      } catch (ClassFormatError e) {
        // The class file cannot be read, such as because its version is too new for this JVM.  The
        // input JAIF file's definition, if any, still determines the type, as for a class that
        // cannot be loaded.  Otherwise, the class file is examined below.
        firstClass = null;
        unreadableFirst = e;
      }
      // The first identifier, such as `Outer$Inner`, can be the binary name of a member type,
      // without its package.  That member type is not a type of the current package, so do not
      // search its member types.
      if (firstClass != null && (firstDot < 0 || isTopLevelClass(firstClass))) {
        // Each later identifier names a member type, declared or inherited, of the type that the
        // preceding identifiers name.  A name whose later identifier names no member type is not
        // resolved here, but a member type that the stub file declares in a supertype of
        // `firstClass` resolves it, and so does a member type that the input JAIF file defines.  If
        // the first identifier names `firstClass`, but which member type the name denotes cannot be
        // determined, then this throws an UndeterminedNameException, so that an import on demand
        // does not supply the name.
        MemberName memberName =
            classMemberFoundBinaryName(firstClass, identifiers(className), 1, cuPkgName, cu);
        if (memberName != null) {
          return memberName;
        }
      } else if (firstName.indexOf('$', cuPkgName.length()) < 0
          && (firstDot < 0
              ? isJaifDefined(binaryName)
              : isJaifDefined(firstName) && isJaifMember(firstName, identifiers, 1))) {
        // The input JAIF file defines the type, such as `p.A`, or both a member annotation
        // interface, such as `p.Outer$A`, and its enclosing type `p.Outer`, which cannot be
        // loaded.  `isJaifMember` excludes a top-level type `p.Outer$A`.  A first identifier that
        // contains `$`, such as `Outer$A`, might name a type that an import on demand makes
        // available rather than a member type of the current package that only the input JAIF file
        // defines, so `jaifSpellingGuess` handles it after the imports.
        return new MemberName(binaryName, false);
      } else if (unreadableFirst != null) {
        // The class file of `firstName` cannot be read, but it lists the member types that the
        // class declares and shows whether the class is a top-level class, as for a fully
        // qualified name in `classpathBinaryName`.  The unreadable class might be the type that
        // `className` denotes:  if which type the name denotes cannot be determined, then this
        // throws an UndeterminedNameException, so that an import on demand does not supply the
        // name.  A name whose later identifier names no member type that the search finds is not
        // resolved here, as above.
        MemberName memberName =
            unreadablePrefixMemberBinaryName(firstName, identifiers(className), 1, cuPkgName, cu);
        if (memberName != null) {
          return memberName;
        }
      }
    }

    for (String prefix : context.onDemandImports()) {
      MemberName binaryName = onDemandImportBinaryName(prefix, className, cu);
      if (binaryName != null) {
        return binaryName;
      }
    }
    for (String owner : context.staticOnDemandImports()) {
      MemberName binaryName = staticImportBinaryName(owner, identifiers, cu);
      if (binaryName != null) {
        return binaryName;
      }
    }

    {
      // Every Java program implicitly does "import java.lang.*",
      // so see whether this class is in that package.
      MemberName binaryName = onDemandImportBinaryName("java.lang", className, cu);
      if (binaryName != null) {
        return binaryName;
      }
    }

    // A binary name that only the input JAIF file defines does not establish which of its `$`
    // characters separate member types, so use it only after the lookups above, and only if
    // `className` is not the fully qualified name of a type that the stub file or the classpath
    // declares.
    String jaifGuess = jaifSpellingGuess(cuPkgName, context.onDemandImports(), className);
    if (jaifGuess == null) {
      jaifGuess = jaifOnDemandMemberGuess(context.onDemandImports(), identifiers);
    }
    if (jaifGuess != null) {
      MemberName confirmed =
          confirmedFullyQualifiedBinaryName(context.onDemandImports(), className, cu);
      return confirmed != null ? confirmed : new MemberName(jaifGuess, false);
    }

    // No import on demand makes available a type with the resulting name.  Use a guess that an
    // import on demand of a stub-declared type yields, so that a reference to a type that only the
    // stub file names is still converted.
    MemberName guess = onDemandImportGuess(context.onDemandImports(), className, cu, true);
    if (guess != null) {
      return guess;
    }

    MemberName binaryName = classBinaryName(className, cu);
    if (binaryName != null) {
      return binaryName;
    }

    // An import on demand does not make an inaccessible type available, so such a type does not
    // shadow the package that the first identifier of a qualified name names (JLS 6.5.2).  Use a
    // guess from an inaccessible stub-declared type only if the name is not a fully qualified one.
    return onDemandImportGuess(context.onDemandImports(), className, cu, false);
  }

  /**
   * Returns the binary name of the type that {@code className}, as a fully qualified name, denotes,
   * if the stub file or the classpath declares that type. For example, for {@code q.A}, the result
   * is {@code q.A} if the stub file declares, or the classpath has, a top-level class {@code A} in
   * package {@code q}.
   *
   * <p>The result is null if an import on demand makes available an accessible stub-declared type
   * that the first identifier of {@code className} names, because that type shadows the package of
   * the same name (JLS 6.5.2). The result is also null if the type cannot be determined.
   *
   * @param onDemandImports the prefixes of the imports on demand, such as {@code java.util} for
   *     {@code import java.util.*;}
   * @param className a class name
   * @param cu the stub file's compilation unit, or null not to consider the types that the stub
   *     file declares
   * @return the binary name of the type that the stub file or the classpath declares and that
   *     {@code className} denotes as a fully qualified name, and whether that type is a member type
   *     that cannot be loaded, as for {@link #memberName}; or null
   */
  private @Nullable MemberName confirmedFullyQualifiedBinaryName(
      List<@FullyQualifiedName String> onDemandImports,
      @FullyQualifiedName String className,
      @Nullable CompilationUnit cu) {
    try {
      if (onDemandImportGuess(onDemandImports, className, cu, true) != null) {
        return null;
      }
      MemberName resolved = classBinaryName(className, cu);
      if (resolved == null) {
        return null;
      }
      // `classBinaryName` can yield a guess, such as `q.B$Missing` for `q.B.Missing` where the stub
      // file declares `q.B` without `Missing`.  A guess does not take precedence over a JAIF
      // spelling guess.  The binary name of a member type that cannot be loaded is not a guess,
      // because the classpath declares the member type.
      if (resolved.unloadable()
          || (cu != null && stubDeclarationOfBinaryName(cu, resolved.binaryName()) != null)
          || classExists(resolved.binaryName())) {
        return resolved;
      }
      return null;
    } catch (UndeterminedNameException e) {
      return null;
    }
  }

  /**
   * Returns a binary name that the input JAIF file defines, that no class on the classpath has, and
   * that is {@code className}, with each {@code .} replaced by {@code $}, in the current package or
   * in a package that an import on demand imports from. For example, for {@code Outer.A} in package
   * {@code p}, the result is {@code p.Outer$A} if the input JAIF file defines it. The result is not
   * a binary name that the stub file or a class file shows to be that of another type, such as a
   * top-level type {@code p.Outer$A}, as for {@link #isJaifMember}.
   *
   * <p>The spelling of such a binary name does not establish whether a {@code $} in it separates a
   * member type from its enclosing type or is part of the name of a top-level type. Therefore, it
   * neither establishes that an enclosing type such as {@code p.Outer} exists, nor which types an
   * import on demand makes available. So the caller uses the result only if no other lookup
   * resolves {@code className}.
   *
   * @param cuPkgName the current package, or null for the unnamed package
   * @param onDemandImports the prefixes of the imports on demand, such as {@code java.util} for
   *     {@code import java.util.*;}
   * @param className a class name
   * @return a binary name that the input JAIF file defines and that {@code className} might denote,
   *     or null if there is none
   */
  @SuppressWarnings("signature") // a package name, `.`, and identifiers separated by `$`
  private @Nullable @BinaryName String jaifSpellingGuess(
      @Nullable String cuPkgName,
      List<@FullyQualifiedName String> onDemandImports,
      @FullyQualifiedName String className) {
    List<String> prefixes = new ArrayList<>(onDemandImports.size() + 1);
    if (cuPkgName != null) {
      prefixes.add(cuPkgName);
    }
    prefixes.addAll(onDemandImports);
    @Identifier String[] identifiers = identifiers(className);
    for (String prefix : prefixes) {
      @BinaryName String binaryName = prefix + "." + className.replace('.', '$');
      if (isJaifDefined(binaryName)
          && loadClass(binaryName) == null
          && (identifiers.length == 1
              || isJaifMember(prefix + "." + identifiers[0], identifiers, 1))) {
        return binaryName;
      }
    }
    return null;
  }

  /**
   * Returns the binary name of a member annotation interface that the input JAIF file defines and
   * that {@code identifiers} might name via an import on demand (including the implicit {@code
   * import java.lang.*;}) whose enclosing type cannot be loaded. For example, for {@code Outer.A}
   * via {@code import q.*;}, the result is {@code q.Outer$A} if the input JAIF file defines it and
   * {@code q.Outer} cannot be loaded. Nothing is known about the enclosing type, so it is treated
   * as accessible, as an explicit import {@code q.Outer.A} does.
   *
   * <p>As with {@link #jaifSpellingGuess}, the spelling of the binary name does not establish that
   * the enclosing type exists, so the caller uses the result only if no other lookup resolves the
   * name.
   *
   * @param onDemandImports the prefixes of the imports on demand, such as {@code java.util} for
   *     {@code import java.util.*;}, not including {@code java.lang}
   * @param identifiers a class name that has been split at its {@code .} separators
   * @return a binary name that the input JAIF file defines and that {@code identifiers} might
   *     denote, or null if there is none
   */
  private @Nullable @BinaryName String jaifOnDemandMemberGuess(
      List<@FullyQualifiedName String> onDemandImports, @Identifier String[] identifiers) {
    if (identifiers.length == 1) {
      return null;
    }
    List<@FullyQualifiedName String> prefixes = new ArrayList<>(onDemandImports.size() + 1);
    prefixes.addAll(onDemandImports);
    prefixes.add("java.lang");
    for (String prefix : prefixes) {
      @SuppressWarnings("signature") // a package or type name, `.`, and an identifier
      @FullyQualifiedName String owner = prefix + "." + identifiers[0];
      if (loadClassBinaryName(owner) == null) {
        String binaryName = jaifMemberAnnotationBinaryName(owner, identifiers, 1);
        if (binaryName != null) {
          return binaryName;
        }
      }
    }
    return null;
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
   * class available either. If it is accessible, then the search of its member types determines the
   * result, without a search of that class's member types.
   *
   * @param prefix a package or type name that an import on demand imports from, such as {@code
   *     java.util} for {@code import java.util.*;} or {@code java.util.Map} for {@code import
   *     java.util.Map.*;}
   * @param className a class name
   * @param cu the stub file's compilation unit, or null not to consider the types that the stub
   *     file declares
   * @return the binary name of the class that {@code className} names via the import, and whether
   *     that class is a member type that cannot be loaded, as for {@link #memberName}; or null if
   *     the import on demand {@code prefix.*} does not make available a type that the first
   *     identifier of {@code className} names, or if no type has the name that results
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable MemberName onDemandImportBinaryName(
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
        // Only a member type that is found for each later identifier counts.  A guessed binary
        // name, even of a loadable class, could be that of an unrelated class, such as a top-level
        // class whose name contains `$`.  A member type that cannot be loaded exists, so its binary
        // name is not a guess, and a later import must not supply the name.  The result keeps the
        // status, so that a caller does not treat the member type as absent merely because no class
        // with its binary name loads.
        MemberName declared =
            memberFoundBinaryName(stubType.first(), identifiers, 1, importPackage(cu));
        if (declared != null) {
          return declared;
        }
        // The search of the stub declaration's member types already covers the member types that
        // its classpath counterpart declares and the supertypes of that counterpart that the stub
        // declaration omits.  Searching the counterpart again, by reflection, could find only a
        // member type that the stub declaration rules out, such as one of a classpath supertype
        // whose simple name is that of a supertype that the stub declaration names but that
        // cannot be resolved.  So a later import on demand supplies the name, or, failing that, a
        // guess from the stub declaration does.
        return null;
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
   *     demand, and whether that class is a member type that cannot be loaded, as for {@link
   *     #memberName}; or null if there is none
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable MemberName onDemandImportGuess(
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
        return memberName(stubType.first(), identifiers, 1, importPackage(cu));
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
   * @return the binary name of the class on the classpath, or of the type that the stub file
   *     declares, that {@code identifiers} names via the import, and whether that type is a member
   *     type that cannot be loaded, as for {@link #memberName}; or null if there is none
   * @throws UndeterminedNameException if the import makes available the type that the first element
   *     of {@code identifiers} names, but whether a later identifier names a member type cannot be
   *     determined
   */
  private @Nullable MemberName onDemandImportClasspathBinaryName(
      @FullyQualifiedName String prefix,
      @Identifier String[] identifiers,
      @Nullable CompilationUnit cu) {
    // Only the first identifier is appended to `prefix`.  If the whole class name were, then a
    // name such as `A.B` could resolve to a class `B` of a subpackage `prefix.A`, which the import
    // does not make available, instead of a member type of the type `prefix.A`.
    @SuppressWarnings("signature") // a package or type name, `.`, and an identifier
    @ClassGetName String firstName = prefix + "." + identifiers[0];
    @DotSeparatedIdentifiers String importPackage = importPackage(cu);
    if (!isJaifDefined(firstName)) {
      try {
        loadClass(firstName);
      } catch (ClassFormatError e) {
        // The class file of `firstName` cannot be read, but it shows whether the class is a
        // top-level class of package `prefix`, whether it is accessible, and which member types it
        // declares, as for a fully qualified name in `classpathBinaryName`.  An inaccessible
        // top-level type is not available via the import.  If which type the name denotes cannot
        // be determined, then `unreadablePrefixMemberBinaryName` throws an
        // UndeterminedNameException, so that a later import on demand does not supply the name.
        // The class file of an annotation interface that the input JAIF file defines is handled
        // below instead, so that the definition determines it.
        @SuppressWarnings("signature") // the name of a class in a package
        @BinaryName String firstBinaryName = firstName;
        ClassFileInfo info = readClassFileInfo(firstBinaryName);
        if (info != null
            && !info.nested()
            && (info.accessFlags() & java.lang.reflect.Modifier.PUBLIC) == 0
            && !prefix.equals(importPackage)) {
          return null;
        }
        return unreadablePrefixMemberBinaryName(firstName, identifiers, 1, importPackage, cu);
      }
    }
    String firstBinaryName;
    try {
      firstBinaryName = loadClassBinaryName(firstName);
    } catch (ClassFormatError e) {
      if (importedOwner(prefix) == null) {
        // If `prefix` names a package, then only the top-level class `prefix.N`, where `N` is
        // `identifiers[0]`, could be available via the import.  That is not the class whose class
        // file cannot be read, because `loadClass(firstName)` above did not throw.
        if (mayNameUnloadableClass(prefix)) {
          // The class whose class file cannot be read might be a member type of type `prefix`.
          throw e;
        }
        // The class whose class file cannot be read is unrelated to the import, such as `p.A$B$N`
        // for `import p.A.B.*;` where `p.A$B` is a top-level class.
        return null;
      }
      if (mayImportUnloadableMemberType(prefix, identifiers[0], importPackage)) {
        // The name might denote the class whose class file cannot be read, so a later import must
        // not supply the name.
        throw e;
      }
      // The class file of the type `prefix` shows that the import does not make available a member
      // type named `identifiers[0]`.
      return null;
    }
    if (firstBinaryName == null) {
      if (mayImportUnloadableMemberType(prefix, identifiers[0], importPackage)) {
        // The name denotes, or might denote, a member type that type `prefix` declares but that
        // cannot be loaded, so its member types cannot be determined.  A later import must not
        // supply the name.
        throw new UndeterminedNameException();
      }
      // The input JAIF file might define a member annotation interface, such as `q.Outer$A`, whose
      // enclosing type `q.Outer` can neither be loaded nor is defined by the JAIF file.  Its
      // spelling does not establish that `q.Outer` exists, so it does not establish that the
      // import makes `Outer` available.  `jaifOnDemandMemberGuess` might still yield it.
      return null;
    }
    Class<?> first;
    try {
      first = loadClass(firstBinaryName);
    } catch (ClassFormatError e) {
      if (!isJaifDefined(firstBinaryName)) {
        throw e;
      }
      // The class file of an annotation interface that the input JAIF file defines cannot be read,
      // such as because its version is too new for this JVM.  Treat it as one that cannot be
      // loaded, so that the definition determines it.
      first = null;
    }
    if (first == null) {
      // A type that `loadClassBinaryName` finds but that cannot be loaded or read is an annotation
      // interface that the input JAIF file defines, which is accessible.  A later identifier names
      // a member type only if the input JAIF file also defines it.
      if (identifiers[0].indexOf('$') >= 0) {
        // The first identifier, such as `Outer$A` via `import q.*;`, might be the binary name of a
        // member type, without its package, which the import does not make available.  The JAIF
        // file's spelling `q.Outer$A` does not establish that it is instead a top-level type, so
        // the import does not determine the type.  `jaifSpellingGuess` might still yield it.
        return null;
      }
      if (identifiers.length == 1) {
        return new MemberName(firstBinaryName, false);
      }
      @SuppressWarnings(
          "signature") // a binary name, followed by identifiers that each follow a `$`
      @BinaryName String result =
          firstBinaryName
              + "$"
              + String.join("$", Arrays.copyOfRange(identifiers, 1, identifiers.length));
      if (isJaifMember(firstBinaryName, identifiers, 1)) {
        return new MemberName(result, false);
      }
      // A loadable class with this binary name, such as a top-level class `q.Outer$A`, is the
      // member type only if its class file does not record another nesting.
      return loadClass(result) != null && isPossibleMemberChain(firstBinaryName, identifiers, 1)
          ? new MemberName(result, false)
          : null;
    }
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
    // If whether a later identifier names a member type cannot be determined, then this throws:
    // the import makes `first` available, so the name denotes a member type of `first`, and a later
    // import must not supply the name.  A name whose later identifier names no member type yields
    // null, so that a later import can supply the name, but a member type that the stub file
    // declares in a supertype of `first`, or in its stub declaration, resolves it, and so does a
    // member type that the input JAIF file defines, such as `java.util.Map$A`.  A guessed binary
    // name, even of a loadable class or of a stub declaration, could be that of an unrelated type,
    // such as a top-level type `p.Holder$N` for `Holder.N` where `p.Holder` declares no `N`, so it
    // does not count as a member type.  A member type that cannot be loaded exists, so its binary
    // name is not a guess.
    return classMemberFoundBinaryName(first, identifiers, 1, importPackage, cu);
  }

  /**
   * Returns the binary name of a member annotation interface that the input JAIF file defines and
   * that the elements of {@code identifiers} from index {@code start} name as a member of the type
   * {@code owner}, or null if the input JAIF file defines no such annotation interface. The
   * identifier at index {@code start} names a member type of {@code owner}; each later identifier
   * names a member type of the type that the preceding identifiers name.
   *
   * <p>As for {@link #isJaifMember}, a class on the classpath with the same binary name that is not
   * that member type, such as a top-level class {@code q.Outer$String}, contradicts the nesting
   * that the binary name suggests, so it is not the result.
   *
   * @param owner the fully qualified name of the type whose member type the identifier at index
   *     {@code start} names
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of {@code
   *     owner}; less than the length of {@code identifiers}
   * @return the binary name of the annotation interface that the input JAIF file defines, or null
   */
  private @Nullable @BinaryName String jaifMemberAnnotationBinaryName(
      String owner, @Identifier String[] identifiers, int start) {
    // As in `loadClassBinaryName`, some `.` separators of `owner` might be `$` in the binary name.
    StringBuilder candidate = new StringBuilder(owner);
    int dot = candidate.length();
    while (true) {
      String ownerBinaryName = candidate.toString();
      if (isJaifMember(ownerBinaryName, identifiers, start)) {
        return memberBinaryNameGuess(ownerBinaryName, identifiers, start);
      }
      dot = candidate.lastIndexOf(".", dot - 1);
      if (dot < 0) {
        return null;
      }
      candidate.setCharAt(dot, '$');
    }
  }

  /**
   * Returns true if the class on the classpath that a fully qualified name refers to declares a
   * member type named {@code identifier} that is accessible to an import in the given package,
   * according to its class file, or if that cannot be determined. A caller uses this method after
   * the member type fails to load, to tell a member type that exists but cannot be loaded, such as
   * because its superclass is not on the classpath, from an absent or inaccessible one, which does
   * not shadow a type that a later import on demand makes available.
   *
   * @param ownerName a fully qualified name, such as {@code p.Owner}
   * @param identifier the simple name of a member type
   * @param importPackage the package in which the import is written; the unnamed package is {@code
   *     ""}
   * @return true if the class that {@code ownerName} refers to declares a member type named {@code
   *     identifier} that is accessible to an import in {@code importPackage}, or if that cannot be
   *     determined; false if no class has the name, or the class declares no such member type or an
   *     inaccessible one
   * @throws ClassFormatError if the class file of a class that {@code ownerName} might refer to
   *     cannot be read
   */
  private boolean mayImportUnloadableMemberType(
      String ownerName,
      @Identifier String identifier,
      @DotSeparatedIdentifiers String importPackage) {
    Class<?> owner = importedOwner(ownerName);
    if (owner == null) {
      return false;
    }
    try {
      if (!declaresMemberTypeNamed(owner, identifier)) {
        return false;
      }
    } catch (LinkageError | SecurityException e) {
      // Whether `owner` declares the member type cannot be determined.
      return true;
    }
    DeclaredMemberTypes memberTypes = readDeclaredMemberTypeNames(owner);
    Integer accessFlags = memberTypes == null ? null : memberTypes.accessFlags().get(identifier);
    // If the access flags are unknown, then the member type might be accessible.
    return accessFlags == null
        || owner.isInterface()
        || isImportAccessible(accessFlags, owner.getPackageName(), importPackage);
  }

  /**
   * Returns the class on the classpath whose member types the import on demand {@code ownerName.*}
   * imports.
   *
   * @param ownerName a fully qualified name of a type or a package, such as {@code p.Owner}
   * @return the class that {@code ownerName} refers to, or null if it refers to no class that can
   *     be loaded, such as because it is the name of a package
   * @throws ClassFormatError if the class file of a class that {@code ownerName} might refer to
   *     cannot be read
   */
  private @Nullable Class<?> importedOwner(String ownerName) {
    String ownerBinaryName = loadClassBinaryName(ownerName);
    Class<?> owner = ownerBinaryName == null ? null : loadClass(ownerBinaryName);
    return owner == null || isKnownNotNamed(owner, ownerName) ? null : owner;
  }

  /**
   * Returns true if a fully qualified name might denote a class that exists but that cannot be
   * loaded. As for {@link #loadClassBinaryName}, each {@code .} in the name might separate a member
   * type from its enclosing type.
   *
   * @param fqName a fully qualified name of a type or a package, such as {@code p.Owner}
   * @return true if {@code fqName} might denote a class that exists but that cannot be loaded
   * @throws ClassFormatError if the class file of a class that {@code fqName} might denote cannot
   *     be read
   */
  @SuppressWarnings("signature") // string manipulation of signature strings
  private static boolean mayNameUnloadableClass(String fqName) {
    StringBuilder candidate = new StringBuilder(fqName);
    int dot = candidate.length();
    while (true) {
      String binaryName = candidate.toString();
      if (loadClass(binaryName) == null && existsButCannotBeLoaded(binaryName)) {
        return true;
      }
      dot = candidate.lastIndexOf(".", dot - 1);
      if (dot < 0) {
        return false;
      }
      candidate.setCharAt(dot, '$');
    }
  }

  /**
   * Returns true if a class on the classpath is known not to be the one that a fully qualified name
   * denotes. {@link #loadClassBinaryName} reads some {@code .} separators of a name as {@code $},
   * so for {@code p.Outer.Base} it can yield an unrelated top-level class {@code p.Outer$Base}.
   *
   * @param clazz a class on the classpath, whose binary name {@link #loadClassBinaryName} returned
   *     for {@code fqName}
   * @param fqName a fully qualified name
   * @return true if the canonical name of {@code clazz} is not {@code fqName}; false if it is, or
   *     if it cannot be determined because a class that declares {@code clazz} cannot be loaded or
   *     read
   */
  private static boolean isKnownNotNamed(Class<?> clazz, String fqName) {
    try {
      return !fqName.equals(clazz.getCanonicalName());
    } catch (LinkageError | SecurityException e) {
      return false;
    }
  }

  /**
   * A type that the stub file declares and that the first identifier of a class name names via an
   * import on demand, whether or not the import makes the type available. For example, for {@code
   * SimpleEntry} via {@code import java.util.AbstractMap.*;}, it is the stub declaration of {@code
   * java.util.AbstractMap.SimpleEntry}, if the stub file declares that type.
   *
   * <p>{@link #memberName} yields the binary name of the type that the whole class name names. This
   * record does not hold that binary name, because computing it can throw {@link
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
   * Returns the binary name of the type that {@code identifiers} names via a static import from the
   * type {@code owner}: a single-static-import {@code owner.identifiers[0]} or a
   * static-import-on-demand {@code owner.*}. A static import makes available only the accessible
   * static member types, declared or inherited, of {@code owner} (JLS 7.5.3, 7.5.4).
   *
   * @param owner the fully qualified name of the type that the static import imports from
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param cu the stub file's compilation unit in which the import is written, or null not to
   *     consider the types that the stub file declares
   * @return the binary name of the type that {@code identifiers} names via the import, and whether
   *     that type is a member type that cannot be loaded, as for {@link #memberName}; or null if
   *     the import makes available no static member type named {@code identifiers[0]}
   * @throws UndeterminedNameException if whether the import makes available a static member type
   *     named {@code identifiers[0]}, or which type the name denotes, cannot be determined
   */
  private @Nullable MemberName staticImportBinaryName(
      String owner, @Identifier String[] identifiers, @Nullable CompilationUnit cu) {
    String jaifMember = staticImportJaifBinaryName(owner, identifiers, cu);
    if (jaifMember != null) {
      return new MemberName(jaifMember, false);
    }
    return memberChainBinaryName(
        staticImportMember(owner, identifiers[0], cu), identifiers, importPackage(cu), cu);
  }

  /**
   * Returns the binary name of the annotation interface that {@code identifiers} names via a static
   * import from the type {@code owner}, if the input JAIF file defines it and neither the stub file
   * nor the classpath declares it.
   *
   * <p>If {@code identifiers} has multiple elements and the import makes available a member type,
   * declared or inherited, named {@code identifiers[0]}, then the result is null, because the later
   * identifiers name member types of that member type. For example, for {@code X.A} via {@code
   * import static q.Sub.X;} where {@code q.Sub} inherits {@code X} from {@code q.Base}, the name
   * does not denote a {@code q.Sub$X$A} that the input JAIF file defines, just as {@code q.Sub.X.A}
   * does not.
   *
   * @param owner the fully qualified name of the type that the static import imports from
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param cu the stub file's compilation unit in which the import is written, or null not to
   *     consider the types that the stub file declares
   * @return the binary name of the annotation interface that the input JAIF file defines, or null
   * @throws UndeterminedNameException if which type {@code owner} denotes cannot be determined, or
   *     if {@code identifiers} has multiple elements and whether the import makes available a
   *     member type named {@code identifiers[0]} cannot be determined
   */
  private @Nullable @BinaryName String staticImportJaifBinaryName(
      String owner, @Identifier String[] identifiers, @Nullable CompilationUnit cu) {
    Object ownerType = importedOwnerType(owner, cu);
    if (ownerType == null) {
      // The input JAIF file might define a member annotation interface, such as `q.Outer$A`, whose
      // enclosing type `q.Outer` can neither be loaded nor is defined by the JAIF file.  Nothing
      // is known about the enclosing type, so treat the member as static and accessible.
      return jaifMemberAnnotationBinaryName(owner, identifiers, 0);
    }
    if (identifiers.length > 1 && staticImportMember(owner, identifiers[0], cu) != null) {
      // The caller searches the member types of that member type.
      return null;
    }
    // The input JAIF file might define a member annotation interface, such as `java.util.Map$A`,
    // of a type, on the classpath or in the stub file, that declares no member type of that name.
    // The caller checks it before searching the supertypes of the type:  the annotation interface
    // hides every inherited member type of the same name (JLS 8.5).
    return jaifDeclaredMemberAnnotationBinaryName(ownerType, identifiers);
  }

  /**
   * Returns the static member type named {@code identifier} that a static import from the type
   * {@code owner} makes available, as for {@link #staticImportBinaryName}. A caller that seeks the
   * type that {@code identifier} alone names checks first that {@link #staticImportJaifBinaryName}
   * returns null.
   *
   * @param owner the fully qualified name of the type that the static import imports from
   * @param identifier the simple name of a member type
   * @param cu the stub file's compilation unit in which the import is written, or null not to
   *     consider the types that the stub file declares
   * @return the member type: a {@link TypeDeclaration} of the stub file, a {@link Class} on the
   *     classpath, a {@link JaifMemberType}, or null if the import makes available no static member
   *     type named {@code identifier}
   * @throws UndeterminedNameException if whether the import makes available a static member type
   *     named {@code identifier} cannot be determined
   */
  private @Nullable Object staticImportMember(
      String owner, @Identifier String identifier, @Nullable CompilationUnit cu) {
    Object ownerType = importedOwnerType(owner, cu);
    if (ownerType == null) {
      if (ownerClassFileExists(owner)) {
        // The owner exists but cannot be loaded, such as because a class that it depends on is
        // not on the classpath, so whether the import makes available a member type named
        // `identifier` cannot be determined.
        throw new UndeterminedNameException();
      }
      return null;
    }
    Object member = staticMemberType(ownerType, identifier, importPackage(cu), cu);
    if (member == UndeterminedMemberType.PROTECTED_FALLBACK) {
      // The only candidate is protected in another package.  A static import is not in the body of
      // a
      // subclass, so the member type is not accessible to it.
      return null;
    }
    if (member instanceof UndeterminedMemberType) {
      // The import might make available a member type named `identifier`, which would shadow every
      // type that a later lookup could find.
      throw new UndeterminedNameException();
    }
    return isImportAccessible(member, cu) ? member : null;
  }

  /**
   * Returns the binary name of a member annotation interface that the input JAIF file defines as a
   * member of {@code owner} named {@code identifiers[0]}, followed by the remaining identifiers, if
   * {@code owner} declares no member type named {@code identifiers[0]}, neither in the stub file
   * nor on the classpath. Otherwise returns null. An annotation interface is implicitly static, and
   * the JAIF file does not record its accessibility, so it is treated as accessible.
   *
   * <p>A member type that {@code owner} declares, even one that is not static, not accessible, or
   * cannot be loaded, prevents this fallback. A member type that the JAIF file defines as a member
   * of {@code owner} would hide every inherited member type of the same name (JLS 8.5), so an
   * inherited member type does not prevent it.
   *
   * @param owner a {@link TypeDeclaration} of the stub file or a {@link Class} on the classpath,
   *     that a static import imports from
   * @param identifiers a type name that has been split at its {@code .} separators
   * @return the binary name of the annotation interface that the input JAIF file defines, or null
   */
  private @Nullable @BinaryName String jaifDeclaredMemberAnnotationBinaryName(
      Object owner, @Identifier String[] identifiers) {
    String ownerBinaryName;
    try {
      if (owner instanceof TypeDeclaration<?> ownerDecl) {
        if (memberTypeDeclaration(ownerDecl, identifiers[0]) != null
            || classpathDeclaredMemberType(ownerDecl, identifiers[0]) != null) {
          // `owner` declares the member type, but it is not a static member type.
          return null;
        }
        ownerBinaryName = qualifiedStubBinaryName(ownerDecl);
      } else if (owner instanceof Class<?> ownerClass) {
        if (declaredMemberType(ownerClass, identifiers[0]) != null) {
          // `owner` declares the member type, but it is not a static member type.
          return null;
        }
        ownerBinaryName = ownerClass.getName();
      } else {
        return null;
      }
    } catch (UnloadableMemberTypeException
        | NoClassDefFoundError
        | IncompatibleClassChangeError
        | SecurityException e) {
      // `owner` declares the member type, or whether it does cannot be determined.  An
      // IncompatibleClassChangeError means that the class files of the member type and of `owner`
      // disagree about whether `owner` declares it.
      return null;
    }
    // A class with the same binary name that is not that member type, such as a top-level class
    // `q.Outer$String`, contradicts the nesting that the binary name suggests.
    return isJaifMember(ownerBinaryName, identifiers, 0)
        ? memberBinaryNameGuess(ownerBinaryName, identifiers, 0)
        : null;
  }

  /**
   * Returns the type that a fully qualified name in a static import denotes.
   *
   * @param fqName the fully qualified name of a type
   * @param cu the stub file's compilation unit, or null not to consider the types that the stub
   *     file declares
   * @return the type that {@code fqName} denotes: a {@link TypeDeclaration} of the stub file, a
   *     {@link Class} on the classpath, or null if there is none
   * @throws UndeterminedNameException if {@code fqName} denotes a member type that cannot be
   *     loaded, or if whether an identifier names a member type cannot be determined
   */
  @SuppressWarnings("signature") // a binary name is a valid argument to Class.forName
  private @Nullable Object importedOwnerType(String fqName, @Nullable CompilationUnit cu) {
    if (cu != null) {
      // Do not guess.  A guess, such as `q.Outer$Base` for `q.Outer.Base`, might be the binary name
      // of an unrelated top-level type.
      MemberName resolved = declaredInStubFile(cu, fqName, false);
      if (resolved != null) {
        if (resolved.unloadable()) {
          // The owner is a member type that cannot be loaded, so its member types are unknown.  A
          // type with its binary name that can be loaded is unrelated.
          throw new UndeterminedNameException();
        }
        // Walk the stub declarations that `fqName` names, rather than seeking one with the binary
        // name.  That could find an unrelated type, such as a top-level type `p.Holder$Mid` where
        // `p.Holder.Mid` denotes a member type of the classpath class `p.Holder`.
        TypeDeclaration<?> declaration = stubDeclarationOfName(cu, fqName);
        if (declaration != null) {
          return declaration;
        }
        // The name might denote a member type that only the classpath declares.
        Class<?> clazz = loadClass(resolved.binaryName());
        if (clazz != null) {
          return clazz;
        }
      }
    }
    String binaryName = loadClassBinaryName(fqName);
    if (binaryName == null) {
      return null;
    }
    Class<?> clazz = loadClass(binaryName);
    // `loadClassBinaryName` reads some `.` separators of `fqName` as `$`, so `clazz` might be an
    // unrelated class, such as a top-level class `q.Mid$Outer` for `q.Mid.Outer`.
    return clazz != null && hasNestingOf(clazz, fqName, binaryName) ? clazz : null;
  }

  /**
   * Returns true if a class that {@link #loadClassBinaryName} found for a fully qualified name is
   * the type that the name denotes: each identifier of the name whose preceding {@code .} the
   * binary name replaces by {@code $} names a member type of the type that the preceding
   * identifiers name. A {@code $} that the name itself contains, as in a top-level class {@code
   * q.Mid$Outer} written as such, is part of an identifier. If how the class is nested cannot be
   * determined, then this method returns true.
   *
   * @param clazz the class whose binary name is {@code binaryName}
   * @param fqName a fully qualified name, such as {@code q.Mid.Outer}
   * @param binaryName {@code fqName} with its last zero or more {@code .} separators replaced by
   *     {@code $}, such as {@code q.Mid$Outer}
   * @return true unless {@code clazz} is known not to be the type that {@code fqName} denotes
   */
  private static boolean hasNestingOf(Class<?> clazz, String fqName, String binaryName) {
    // The `.` separators that `binaryName` replaces are the last ones of `fqName`.
    int lastKept = fqName.length();
    int replaced = 0;
    while (true) {
      int dot = fqName.lastIndexOf('.', lastKept - 1);
      if (dot < 0 || binaryName.charAt(dot) != '$') {
        break;
      }
      replaced++;
      lastKept = dot;
    }
    if (replaced == 0) {
      return true;
    }
    try {
      Class<?> c = clazz;
      String rest = fqName;
      for (int i = 0; i < replaced; i++) {
        int dot = rest.lastIndexOf('.');
        String simpleName = rest.substring(dot + 1);
        if (c == null || !c.getSimpleName().equals(simpleName)) {
          return false;
        }
        c = c.getDeclaringClass();
        rest = rest.substring(0, dot);
      }
      return c != null && c.getName().equals(rest);
    } catch (LinkageError | SecurityException e) {
      // How the class is nested cannot be determined.
      return true;
    }
  }

  /**
   * Returns true if the class loader that {@link #loadClass} uses finds a class file for a type
   * with the given fully qualified name, whether or not the type can be loaded. A fully qualified
   * name does not indicate which of its identifiers name packages and which name enclosing types,
   * so this method tries each possibility, as {@link #loadClassBinaryName} does.
   *
   * <p>A class file for a binary name in which some {@code .} separators are {@code $}, such as
   * {@code q$Outer} for {@code q.Outer}, can be that of an unrelated class, such as a top-level
   * class whose name contains {@code $}. Such a class file counts only if no class file contradicts
   * the nesting that the binary name suggests, as {@link #isPossibleMemberChain} determines.
   *
   * @param fqName the fully qualified name of a type
   * @return true if there is a class file for a type named {@code fqName}
   */
  @SuppressWarnings("signature") // string manipulation of names
  private static boolean ownerClassFileExists(String fqName) {
    if (hasClassFile(fqName)) {
      return true;
    }
    @Identifier String[] identifiers = identifiers(fqName);
    String outermost = fqName;
    // `outermost` consists of the first `start` identifiers, and the others name member types.
    for (int start = identifiers.length - 1; start > 0; start--) {
      outermost = outermost.substring(0, outermost.lastIndexOf('.'));
      if (hasClassFile(memberBinaryNameGuess(outermost, identifiers, start))
          && isPossibleMemberChain(outermost, identifiers, start)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true unless the class file of a class whose binary name is {@code ownerBinaryName}
   * followed by some of the elements of {@code identifiers} from index {@code start} on, each
   * preceded by {@code $}, records that the class is not the member type that those identifiers
   * name, as {@link #isPossibleMemberClassFile} determines. For example, for {@code q.Outer} and
   * the identifiers {@code A} and {@code B}, the class files of {@code q.Outer$A} and {@code
   * q.Outer$A$B} are checked. A class file that is absent or that cannot be read does not
   * contradict the nesting.
   *
   * @param ownerBinaryName the binary name of a type
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that names a member type of
   *     the type named {@code ownerBinaryName}
   * @return false if a class file is known not to be that of the member type that its binary name
   *     suggests, and true otherwise
   */
  @SuppressWarnings("signature") // a binary name, `$`, and an identifier
  private static boolean isPossibleMemberChain(
      String ownerBinaryName, @Identifier String[] identifiers, int start) {
    String enclosing = ownerBinaryName;
    for (int i = start; i < identifiers.length; i++) {
      @BinaryName String member = enclosing + "$" + identifiers[i];
      if (!isPossibleMemberClassFile(member, enclosing, identifiers[i])) {
        return false;
      }
      enclosing = member;
    }
    return true;
  }

  /**
   * Returns the static member type named {@code identifier} that {@code owner} declares or
   * inherits.
   *
   * @param owner a {@link TypeDeclaration} of the stub file, a {@link Class} on the classpath, or
   *     null
   * @param identifier the simple name of a member type
   * @param usePackage the package in which the static import is written; an inherited member type
   *     that is not accessible there is skipped, so that the search continues with the other
   *     supertypes. The unnamed package is {@code ""}.
   * @param cu the stub file's compilation unit in which the import is written, or null; as for
   *     {@link #classMemberType(Class, String, String, String, CompilationUnit)}
   * @return the static member type: a {@link TypeDeclaration} of the stub file, a {@link Class} on
   *     the classpath, a {@link JaifMemberType}, null if there is none, {@link
   *     UndeterminedMemberType#INSTANCE} if whether there is one cannot be determined, or {@link
   *     UndeterminedMemberType#PROTECTED_FALLBACK} if the only candidate cannot be loaded and is
   *     protected in a package other than {@code usePackage}
   */
  private @Nullable Object staticMemberType(
      @Nullable Object owner,
      @Identifier String identifier,
      @DotSeparatedIdentifiers String usePackage,
      @Nullable CompilationUnit cu) {
    Object member;
    if (owner instanceof TypeDeclaration<?> ownerDecl) {
      // As for a class on the classpath, an inherited member type that is not accessible where the
      // import is written, or that is not static, is skipped, so that the search continues with the
      // other supertypes.
      member = memberType(ownerDecl, identifier, usePackage, true);
      if (member instanceof UnloadableMemberType unloadable) {
        // The member type cannot be loaded, but the class file of the classpath class that declares
        // it might record whether it is static, even if that class cannot be linked.
        return unloadableStaticMemberType(
            classpathClass(ownerDecl),
            stubPackage(ownerDecl),
            unloadable.binaryName(),
            unloadable.accessFlags(),
            usePackage);
      }
    } else if (owner instanceof Class<?> ownerClass) {
      try {
        member = declaredMemberType(ownerClass, identifier);
      } catch (NoClassDefFoundError | IncompatibleClassChangeError | SecurityException e) {
        // Whether `ownerClass` declares the member type cannot be determined.  An
        // IncompatibleClassChangeError means that the class files of the member type and of
        // `ownerClass` disagree about whether `ownerClass` declares it.
        return UndeterminedMemberType.INSTANCE;
      } catch (UnloadableMemberTypeException e) {
        // `ownerClass` declares the member type, which hides the ones in its supertypes, but the
        // member type cannot be loaded.
        @SuppressWarnings("signature") // a binary name, `$`, and an identifier
        @BinaryName String binaryName = ownerClass.getName() + "$" + identifier;
        return unloadableStaticMemberType(
            ownerClass, ownerClass.getPackageName(), binaryName, e.accessFlags, usePackage);
      }
      if (member == null) {
        // `classMemberType` applies the rules of inheritance and hiding (JLS 8.5).  It skips an
        // inherited member type that is not accessible at the import, which still hides the member
        // types of its declaring class's supertypes, and continues with the other supertypes.  The
        // caller checks whether the result is accessible.
        // A static import imports only static member types, so a member type that is not static
        // is skipped, as an inaccessible one is.
        boolean enclosingSkippedUnlinkable = skippedUnlinkable;
        skippedUnlinkable = false;
        try {
          member =
              classMemberType(
                  ownerClass, identifier, ownerClass.getPackageName(), usePackage, cu, true);
          if (member != null && skippedUnlinkable) {
            // A supertype that the search passed might declare a member type named `identifier`.
            member = UndeterminedMemberType.INSTANCE;
          }
        } finally {
          skippedUnlinkable = enclosingSkippedUnlinkable;
        }
      }
    } else {
      return null;
    }
    if (member instanceof UndeterminedMemberType) {
      return member;
    }
    return isStaticMemberType(member) ? member : null;
  }

  /**
   * Returns the static member type that a static import makes available, where the type that the
   * import imports from declares a member type that cannot be loaded. The access flags that the
   * class file of the declaring class records for the member type determine the result, if they are
   * known.
   *
   * @param declaringClass the class on the classpath that declares the member type, or null if it
   *     cannot be linked
   * @param declaringPackage the package of the class that declares the member type; the unnamed
   *     package is {@code ""}
   * @param binaryName the binary name of the member type
   * @param accessFlags the access flags of the member type, from the InnerClasses attribute of the
   *     class file of the class that declares it, or null if they are unknown. In a class file, a
   *     member type of an interface is explicitly public and static.
   * @param importPackage the package in which the static import is written; the unnamed package is
   *     {@code ""}
   * @return null if the member type is known not to be static or not to be accessible to the
   *     import, so that the import makes available no member type with its name (the member type
   *     still hides the member types of the same name in the supertypes of its declaring class); a
   *     {@link JaifMemberType} if the member type is known to be static and accessible and the
   *     input JAIF file defines an annotation interface with its binary name; and otherwise {@link
   *     UndeterminedMemberType#INSTANCE}
   */
  private @Nullable Object unloadableStaticMemberType(
      @Nullable Class<?> declaringClass,
      String declaringPackage,
      @BinaryName String binaryName,
      @Nullable Integer accessFlags,
      @DotSeparatedIdentifiers String importPackage) {
    if (accessFlags == null) {
      return UndeterminedMemberType.INSTANCE;
    }
    if (isKnownNonStatic(declaringClass, accessFlags)
        || (!(declaringClass != null && declaringClass.isInterface())
            && !isImportAccessible(accessFlags, declaringPackage, importPackage))) {
      return null;
    }
    if (isJaifDefined(binaryName)) {
      // The class file of the declaring class confirms the identity of the member type, so its
      // exact
      // definition in the input JAIF file describes it, even though its own class file cannot be
      // read.
      return new JaifMemberType(binaryName, true);
    }
    return UndeterminedMemberType.INSTANCE;
  }

  /**
   * Returns true if the given member type is static, explicitly or implicitly. A member interface,
   * enum, record, or annotation interface is implicitly static, as is every member type of an
   * interface (JLS 8.5.1, 9.5).
   *
   * <p>A stub file can omit the {@code static} modifier of a member type. Such a member type is
   * static if the classpath shows that it is, as {@link #classpathMemberAccess} determines.
   *
   * @param member a member type: a {@link TypeDeclaration} of the stub file, a {@link Class} on the
   *     classpath, or null
   * @return true if {@code member} is non-null and static
   */
  private boolean isStaticMemberType(@Nullable Object member) {
    if (member instanceof JaifMemberType) {
      // An annotation interface is implicitly static.
      return true;
    } else if (member instanceof TypeDeclaration<?> memberDecl) {
      if (!(memberDecl instanceof ClassOrInterfaceDeclaration classDecl)
          || classDecl.isInterface()
          || classDecl.isStatic()) {
        return true;
      }
      Node parent = memberDecl.getParentNode().orElse(null);
      if ((parent instanceof ClassOrInterfaceDeclaration parentDecl && parentDecl.isInterface())
          || parent instanceof AnnotationDeclaration) {
        return true;
      }
      if (!(parent instanceof TypeDeclaration<?> declaringType)) {
        return false;
      }
      ClasspathMemberAccess access = classpathMemberAccess(declaringType, memberDecl);
      // The flags include `static` if an interface declares the member type.
      return access != null && !isKnownNonStatic(null, access.flags());
    } else if (member instanceof Class<?> memberClass) {
      if (java.lang.reflect.Modifier.isStatic(memberClass.getModifiers())
          || memberClass.isInterface()
          || memberClass.isEnum()
          || memberClass.isRecord()) {
        return true;
      }
      try {
        Class<?> declaringClass = memberClass.getDeclaringClass();
        return declaringClass != null && declaringClass.isInterface();
      } catch (LinkageError | SecurityException e) {
        // The declaring class cannot be linked.  A class file records a member type of an interface
        // as static, so the declaring class is not an interface.
        return false;
      }
    }
    return false;
  }

  /**
   * Returns true if the given top-level or member type is accessible to an import on demand in the
   * given compilation unit, as javac determines it: a public type, or a member type of an interface
   * or annotation interface, is accessible; a private member type is not; a protected or
   * package-private type is accessible only in its own package.
   *
   * <p>A stub file can omit the access modifier of a type. For such a type, this method uses the
   * access modifier that the classpath shows for it, as {@link #classpathMemberAccess} determines
   * for a member type, if any, and otherwise treats the type as public.
   *
   * @param member a top-level or member type: a {@link TypeDeclaration} of the stub file, a {@link
   *     Class} on the classpath, or null
   * @param cu a compilation unit of the stub file, in which the import is written, or null for a
   *     name that is not in any compilation unit, which uses the converter's import context
   * @return true if {@code member} is non-null and accessible to an import in {@code cu}
   */
  private boolean isImportAccessible(@Nullable Object member, @Nullable CompilationUnit cu) {
    if (member instanceof JaifMemberType) {
      // The input JAIF file does not record the accessibility of an annotation interface.
      return true;
    } else if (member instanceof Class<?> memberClass) {
      return isClassImportAccessible(memberClass, importPackage(cu));
    }
    if (!(member instanceof TypeDeclaration<?> memberDecl)) {
      return false;
    }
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
      if (parent instanceof TypeDeclaration<?> declaringType) {
        ClasspathMemberAccess access = classpathMemberAccess(declaringType, memberDecl);
        return access == null
            || isImportAccessible(access.flags(), access.declaringPackage(), importPackage(cu));
      }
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
   */
  private static boolean isClassImportAccessible(
      Class<?> clazz, @DotSeparatedIdentifiers String importPackage) {
    if (isImportAccessible(clazz.getModifiers(), clazz.getPackageName(), importPackage)) {
      return true;
    }
    try {
      Class<?> declaringClass = clazz.getDeclaringClass();
      return declaringClass != null && declaringClass.isInterface();
    } catch (LinkageError | SecurityException e) {
      // The declaring class cannot be linked.  A class file records a member type of an interface
      // as public, so the declaring class is not an interface.
      return false;
    }
  }

  /**
   * Returns true if a type with the given access modifiers, which is not a member type of an
   * interface, is accessible to an import in the given package, as for {@link
   * #isClassImportAccessible}.
   *
   * @param modifiers the access modifiers or access flags of a top-level or member type; the access
   *     flags of the JVM and the modifiers of {@link java.lang.reflect.Modifier} agree for {@code
   *     public}, {@code private}, and {@code protected}
   * @param typePackage the package of the type; the unnamed package is {@code ""}
   * @param importPackage the package in which the import is written; the unnamed package is {@code
   *     ""}
   * @return true if the type is accessible to an import in {@code importPackage}
   */
  private static boolean isImportAccessible(
      int modifiers, String typePackage, @DotSeparatedIdentifiers String importPackage) {
    if (java.lang.reflect.Modifier.isPublic(modifiers)) {
      return true;
    }
    return !java.lang.reflect.Modifier.isPrivate(modifiers) && typePackage.equals(importPackage);
  }

  /**
   * Returns the class on the classpath with the same binary name as the given type declaration of
   * the stub file, and that is declared as the type declaration is: a top-level class if the type
   * declaration is top-level, and otherwise a member type of the classpath counterpart, as this
   * method defines it, of the type declaration's enclosing type. An unrelated class can have the
   * same binary name, such as a top-level class {@code p.Base$N} for a member type {@code N} of
   * {@code p.Base}.
   *
   * <p>If the result is null but a class file with the binary name of {@code declaration} might be
   * its counterpart, then this method also adds {@code declaration} to {@link
   * #undeterminedClasspathClasses} or {@link #unlinkableClasspathClasses}.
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
    @BinaryName String binaryName = qualifiedStubBinaryName(declaration);
    Class<?> clazz;
    // If a class file with the binary name of `declaration` might be its counterpart, but that
    // cannot be confirmed, then the set in which to record `declaration`; otherwise null.
    Set<TypeDeclaration<?>> unconfirmed = null;
    try {
      // Do not call `loadClass`, which returns null for a class that exists but cannot be linked,
      // as for a class that is not on the classpath.
      clazz = loadClassIfPresent(binaryName);
      Boolean declaredAs = clazz == null ? Boolean.FALSE : isDeclaredAs(clazz, declaration);
      if (!Boolean.TRUE.equals(declaredAs)) {
        clazz = null;
        if (declaredAs == null) {
          // The counterpart of the enclosing type cannot be confirmed, so neither can that of
          // `declaration`, for the same reason.
          TypeDeclaration<?> enclosing = enclosingTypeDeclaration(declaration);
          unconfirmed =
              enclosing != null && unlinkableClasspathClasses.contains(enclosing)
                  ? unlinkableClasspathClasses
                  : undeterminedClasspathClasses;
        }
      }
    } catch (ClassFormatError | ClassCircularityError e) {
      // The class exists, but it cannot be loaded, or whether it is declared as `declaration` is
      // cannot be determined, so `declaration` has no usable counterpart on the classpath.  The
      // class might nonetheless declare member types that the stub file omits.  A ClassFormatError,
      // such as an UnsupportedClassVersionError, means that a class file cannot be read.  A
      // ClassCircularityError means that the class is its own superclass or superinterface.
      clazz = null;
      unconfirmed = undeterminedClasspathClasses;
    } catch (LinkageError | SecurityException e) {
      // As above, but the class cannot be linked.  A NoClassDefFoundError means that a class that
      // the class depends on, such as its superclass or its declaring class, is not on the
      // classpath.  A SecurityException means that the class loader refuses to load the class or
      // its declaring class.
      clazz = null;
      unconfirmed = unlinkableClasspathClasses;
    }
    classpathClassCache.put(declaration, clazz);
    if (unconfirmed != null && !isKnownNotCounterpart(declaration)) {
      unconfirmed.add(declaration);
    }
    return clazz;
  }

  /**
   * Returns true if {@code clazz} is declared as {@code declaration} is: as a top-level class if
   * {@code declaration} is top-level, and otherwise as a member type of the {@linkplain
   * #classpathClass classpath counterpart} of the enclosing type of {@code declaration}.
   *
   * @param clazz a class on the classpath, with the same binary name as {@code declaration}
   * @param declaration a type declaration in the stub file
   * @return true if {@code clazz} is declared as {@code declaration} is, false if not, or null if
   *     that cannot be determined because {@code clazz} names as its declaring class a class that
   *     might be the counterpart of the enclosing type of {@code declaration}, but that cannot be
   *     confirmed to be
   * @throws LinkageError if the class that declares or encloses {@code clazz} cannot be loaded or
   *     read, or if the class files of {@code clazz} and of that class disagree about whether
   *     {@code clazz} is a member type, so that how {@code clazz} is declared cannot be determined
   * @throws SecurityException if the class loader refuses to load the class that declares {@code
   *     clazz}, such as because its signer differs from that of another class in its package
   */
  private @Nullable Boolean isDeclaredAs(Class<?> clazz, TypeDeclaration<?> declaration) {
    TypeDeclaration<?> enclosing = enclosingTypeDeclaration(declaration);
    // Do not catch a LinkageError or SecurityException:  `classpathClass` treats a class that
    // cannot be read differently than one that cannot be linked.  A NoClassDefFoundError means that
    // the class that declares or encloses `clazz` is not on the classpath.  An
    // IncompatibleClassChangeError means that the class files of `clazz` and of the class that
    // declares it disagree about whether `clazz` is a member type.  A ClassFormatError, such as an
    // UnsupportedClassVersionError, means that the class file of the class that declares or
    // encloses `clazz` cannot be read.  A SecurityException means that the class loader refuses to
    // load the class that declares `clazz`, such as because its signer differs from that of another
    // class in its package.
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
    if (declaringClass == null || !simpleName.equals(declaration.getNameAsString())) {
      return false;
    }
    Class<?> enclosingClass = classpathClass(enclosing);
    if (declaringClass == enclosingClass) {
      return true;
    }
    if (enclosingClass == null
        && (undeterminedClasspathClasses.contains(enclosing)
            || unlinkableClasspathClasses.contains(enclosing))
        && declaringClass.getName().equals(qualifiedStubBinaryName(enclosing))) {
      // `declaringClass` might be the counterpart of `enclosing`, but that cannot be confirmed.
      return null;
    }
    return false;
  }

  /**
   * Returns the binary name of the class that the given fully qualified name refers to: the class
   * that the stub file declares, if the stub file declares it, and otherwise a class on the
   * classpath.
   *
   * @param fqName a fully qualified class name
   * @param cu the stub file's compilation unit, or null not to consider the types that the stub
   *     file declares
   * @return the binary name of the class that {@code fqName} refers to, and whether that class is a
   *     member type that cannot be loaded, as for {@link #memberName}; or null
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable MemberName classBinaryName(
      @FullyQualifiedName String fqName, @Nullable CompilationUnit cu) {
    if (cu != null) {
      MemberName declared = declaredInStubFile(cu, fqName);
      if (declared != null) {
        return declared;
      }
    }
    return classpathBinaryName(fqName, cu);
  }

  /**
   * Returns the binary name of the class that a fully qualified name refers to, where the name's
   * qualifying type is on the classpath, or null if there is none. Unlike {@link
   * #loadClassBinaryName}, this method finds a member type that the type that qualifies it
   * inherits, such as {@code java.util.Map$Entry} for {@code java.util.AbstractMap.Entry}, even if
   * the stub file declares the member type in a supertype of the qualifying type and no class on
   * the classpath has its binary name. As in Java (JLS 6.5.5.2), the shortest prefix of the name
   * that names a top-level class determines the class whose member types, declared or inherited,
   * the remaining identifiers name. So a class whose binary name is the name with some {@code .}
   * separators replaced by {@code $}, such as an unrelated top-level class {@code p.Sub$N} for
   * {@code p.Sub.N}, is not the result unless it is that member type.
   *
   * @param fqName a fully qualified class name
   * @param cu the stub file's compilation unit in which the name is written, or null for a detached
   *     node
   * @return the binary name of the class that {@code fqName} refers to, and whether that class is a
   *     member type that cannot be loaded, as for {@link #memberName}; or null
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private @Nullable MemberName classpathBinaryName(
      @FullyQualifiedName String fqName, @Nullable CompilationUnit cu) {
    String usePackage = importPackage(cu);
    @Identifier String[] identifiers = identifiers(fqName);
    if (identifiers.length == 1 && !usePackage.isEmpty()) {
      // A simple name names a class in the unnamed package, which a name in a named package cannot
      // refer to (JLS 7.4.2).
      return null;
    }
    StringBuilder prefix = new StringBuilder();
    for (int i = 1; i <= identifiers.length; i++) {
      // `prefix` is the first `i` identifiers of the name.
      if (i > 1) {
        prefix.append('.');
      }
      prefix.append(identifiers[i - 1]);
      if (i == 1 && i < identifiers.length && !usePackage.isEmpty()) {
        // A one-identifier prefix names a class in the unnamed package, which a name in a named
        // package cannot refer to (JLS 7.4.2), so in a named package it is part of a package name.
        continue;
      }
      // Probe only the exact spelling of `prefix`, as the name of a top-level class.  A member type
      // that a later identifier names is found by the search of the member types of that class,
      // not by probing the names that `loadClassBinaryName` would.
      @SuppressWarnings("signature") // a top-level class in a package
      @ClassGetName String prefixName = prefix.toString();
      Class<?> prefixClass;
      try {
        prefixClass = loadClass(prefixName);
      } catch (ClassFormatError e) {
        // The class file of `prefix` cannot be read, such as because its version is too new for
        // this JVM.  The class is not absent, so a longer prefix does not name a top-level class.
        return unreadablePrefixMemberBinaryName(prefixName, identifiers, i, usePackage, cu);
      }
      // An identifier of `prefix`, such as `Outer$Inner`, can be part of the binary name of a
      // member type or a local class, which `prefix` does not name.  Continue with a longer prefix.
      if (prefixClass != null && isTopLevelClass(prefixClass)) {
        // `prefixClass` determines the class whose member types the remaining identifiers name.  A
        // name whose later identifier names no member type yields null, but a member type that the
        // stub file declares in a supertype of `prefixClass` resolves it, and so does a member
        // type that the input JAIF file defines.  If which member type the name denotes cannot be
        // determined, then this throws an UndeterminedNameException.
        return classMemberFoundBinaryName(prefixClass, identifiers, i, usePackage, cu);
      }
    }
    // No prefix names a class that can be loaded, but a member type can be loaded even if the class
    // that declares it cannot.
    try {
      String binaryName = loadClassBinaryName(fqName);
      return binaryName == null ? null : new MemberName(binaryName, false);
    } catch (ClassFormatError e) {
      // A class file cannot be read, so whether a candidate names the class cannot be determined.
      throw new UndeterminedNameException();
    }
  }

  /**
   * Returns the binary name of the type that {@code identifiers} names, where the first {@code end}
   * identifiers name a class that cannot be loaded because its class file cannot be read. That
   * class might declare or inherit any member type, but its class file lists the member types that
   * it declares, so a member type that it declares, and that can be loaded, is found as for {@link
   * #unloadableMemberChainPrefix}.
   *
   * <p>The class must be a top-level class, which its class file shows by having no InnerClasses
   * entry for the class itself (JVMS 4.7.6). A class whose binary name contains {@code $}, such as
   * {@code p.Host$Gen}, can be a top-level class or a member type; if it is not a top-level class,
   * then the prefix does not name it.
   *
   * @param prefixName the fully qualified name of the class that the first {@code end} elements of
   *     {@code identifiers} name, such as {@code p.Host} for the identifiers {@code Host} and
   *     {@code N} and an {@code end} of 1
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param end the number of elements of {@code identifiers} that name the class {@code prefixName}
   * @param usePackage the package in which the name is written, as for {@link
   *     #classMemberBinaryName}
   * @param cu the stub file's compilation unit in which the name is written, or null
   * @return the binary name of the type that {@code identifiers} names, and whether that type is a
   *     member type that cannot be loaded, as for {@link #memberName}; or null if an identifier
   *     names no member type that the search finds
   * @throws UndeterminedNameException if the type that {@code identifiers} names cannot be
   *     determined
   */
  private @Nullable MemberName unreadablePrefixMemberBinaryName(
      @ClassGetName String prefixName,
      @Identifier String[] identifiers,
      int end,
      @Nullable String usePackage,
      @Nullable CompilationUnit cu) {
    @SuppressWarnings("signature") // the name of a class in a package, which has no array brackets
    @BinaryName String binaryName = prefixName;
    if (end == identifiers.length && identifiers[end - 1].indexOf('$') < 0) {
      // The name denotes the class itself, whose binary name is the name, because its last
      // identifier has no `$` and no shorter prefix names a loadable top-level class.  The
      // supertypes of the class cannot be read.  The name is unresolved, which yields the same
      // descriptor, but the input JAIF file's exact definition of the class, if any, still
      // supplies its `@Target`.
      throw new UndeterminedNameException(binaryName);
    }
    // Whether the class is a top-level class can be read from its class file without loading it.
    // A class whose name contains `$`, such as `Outer$Inner`, can be a member type or a local
    // class, which the prefix does not name.  If the InnerClasses attribute of the class file has
    // an entry for the class itself, or if the class file cannot be read, then the type that the
    // name denotes cannot be determined.
    ClassFileInfo info = readClassFileInfo(binaryName);
    if (info == null || info.nested()) {
      throw new UndeterminedNameException();
    }
    if (end == identifiers.length) {
      // The name denotes the class itself, a top-level class whose name contains `$`, so its binary
      // name is the name.  The supertypes of the class cannot be read.  The name is unresolved,
      // which yields the same descriptor, but the input JAIF file's exact definition of the class,
      // if any, still supplies its `@Target`.
      throw new UndeterminedNameException(binaryName);
    }
    MemberChainPrefix prefix = unloadableMemberChainPrefix(binaryName, identifiers, end);
    Class<?> loaded = prefix.loaded();
    if (loaded == null) {
      return new MemberName(prefix.binaryName(), true);
    }
    return classMemberFoundBinaryName(loaded, identifiers, prefix.end(), usePackage, cu);
  }

  /**
   * The binary name of the type that a type name denotes, as {@link #memberName} or {@link
   * #resolve} returns it. Because the status is part of the result for each name, rather than a
   * property of the binary name, a name that denotes an unloadable member type does not affect
   * another name that has the same binary name, such as one that denotes an unrelated top-level
   * class whose name contains {@code $}.
   *
   * @param binaryName the binary name of the type that the name denotes, which might be a guess
   * @param unloadable true if the type that the name denotes is a member type that the classpath
   *     declares but that cannot be loaded. Then {@code binaryName} is not a guess, and that member
   *     type exists, so no other scope or import supplies the name. A class with that binary name
   *     that can be loaded is not the type that the name denotes. The supertypes of the member type
   *     cannot be determined. If a name continues past a member type that cannot be loaded, then
   *     class files show which type it denotes, as for {@link #unloadableMemberChainPrefix}; if
   *     that type can be loaded, then this is false.
   * @param guessedIdentifiers if {@code binaryName} is a guess that {@link #memberBinaryNameGuess}
   *     made, the identifiers that it appended, each preceded by {@code $}; otherwise empty
   */
  private record MemberName(
      @BinaryName String binaryName,
      boolean unloadable,
      List<@Identifier String> guessedIdentifiers) {

    /**
     * Creates a MemberName whose binary name is not a guess that {@link #memberBinaryNameGuess}
     * made.
     *
     * @param binaryName the binary name of the type that the name denotes
     * @param unloadable true if the type that the name denotes is a member type that the classpath
     *     declares but that cannot be loaded
     */
    MemberName(@BinaryName String binaryName, boolean unloadable) {
      this(binaryName, unloadable, List.of());
    }
  }

  /**
   * Returns the binary name of the type that {@code identifiers} names, where {@code declaration}
   * is the type that the elements of {@code identifiers} before index {@code start} name, and
   * whether the type that {@code identifiers} names is a member type that cannot be loaded. Each
   * remaining identifier names a member type, declared or inherited, as for {@link #memberType}. If
   * an identifier names no member type of the type that the preceding identifiers name, the binary
   * name is that type's binary name followed by the identifier and the ones after it, each preceded
   * by {@code $}. For example, if the stub file declares a class {@code B} in package {@code p},
   * and {@code B} has no member type {@code Missing}, then the binary name for {@code B.Missing.X}
   * is {@code p.B$Missing$X}.
   *
   * <p>An inherited member type is a candidate only if it is accessible where the name is written,
   * as for {@link #classMemberBinaryName}.
   *
   * @param declaration a type declaration in the stub file
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of {@code
   *     declaration}
   * @param usePackage the package in which the name is written, or null not to check whether an
   *     inherited member type is accessible there; the unnamed package is {@code ""}
   * @return the binary name of the type that {@code identifiers} names, and whether that type is a
   *     member type that cannot be loaded
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private MemberName memberName(
      TypeDeclaration<?> declaration,
      @Identifier String[] identifiers,
      int start,
      @Nullable String usePackage) {
    if (start == identifiers.length) {
      return new MemberName(qualifiedStubBinaryName(declaration), false);
    }
    Object nestedType = memberType(declaration, identifiers[start], usePackage);
    // True if only the binary name of a class file indicates that the name denotes a member type.
    boolean onlyByBinaryName =
        nestedType instanceof UndeterminedMemberType
            && isMemberTypeOfUnlinkableClass(declaration, identifiers[start]);
    if (nestedType instanceof TypeDeclaration<?> nestedDecl) {
      return memberName(nestedDecl, identifiers, start + 1, usePackage);
    } else if (nestedType instanceof Class<?> nestedClass) {
      return classMemberBinaryName(
          nestedClass,
          identifiers,
          start + 1,
          usePackage,
          declaration.findCompilationUnit().orElse(null));
    } else if (nestedType instanceof UndeterminedMemberType && !onlyByBinaryName) {
      throw new UndeterminedNameException();
    } else if (nestedType instanceof JaifMemberType jaifMember) {
      // If `declaration` inherits the member type, then its binary name does not start with that of
      // `declaration`, as the guess below does.
      return start + 1 == identifiers.length
          ? new MemberName(jaifMember.binaryName(), jaifMember.unloadable())
          : guessedMemberName(jaifMember.binaryName(), identifiers, start + 1);
    } else if (nestedType instanceof UnloadableMemberType unloadable) {
      return unloadableMemberChainBinaryName(
          unloadable,
          identifiers,
          start + 1,
          usePackage,
          declaration.findCompilationUnit().orElse(null));
    }
    // `memberType` returned null, or a class file has the binary name of the member type but the
    // class that would declare it cannot be linked.
    return guessedMemberName(qualifiedStubBinaryName(declaration), identifiers, start);
  }

  /**
   * Returns the binary name of the type that {@code identifiers} names, where {@code unloadable} is
   * the type that the elements of {@code identifiers} before index {@code start} name. The class
   * file of each member type that cannot be loaded must list the member type that the next
   * identifier names, as for {@link #unloadableMemberChainPrefix}. The search continues, as for
   * {@link #classMemberBinaryName}, from the first member type that can be loaded.
   *
   * @param unloadable a member type that a class on the classpath declares but that cannot be
   *     loaded
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of {@code
   *     unloadable}
   * @param usePackage the package in which the name is written, as for {@link
   *     #classMemberBinaryName}
   * @param cu the stub file's compilation unit in which the name is written, as for {@link
   *     #classMemberBinaryName}, or null
   * @return the binary name of the type that {@code identifiers} names, and whether that type is a
   *     member type that cannot be loaded, as for {@link #memberName}
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined
   */
  private MemberName unloadableMemberChainBinaryName(
      UnloadableMemberType unloadable,
      @Identifier String[] identifiers,
      int start,
      @Nullable String usePackage,
      @Nullable CompilationUnit cu) {
    MemberChainPrefix prefix = unloadableMemberChainPrefix(unloadable, identifiers, start);
    Class<?> loaded = prefix.loaded();
    if (loaded == null) {
      return new MemberName(prefix.binaryName(), true);
    }
    return classMemberBinaryName(loaded, identifiers, prefix.end(), usePackage, cu);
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

    /**
     * The fully qualified name, which is also a binary name, of a top-level class whose class file
     * cannot be read and that the name being resolved denotes in its entirety, or null if the
     * resolution did not identify such a class. For example, it is {@code q.A} if the name is
     * {@code q.A}, no prefix of it names a class, and the class file {@code q/A.class} is too new
     * for this JVM.
     */
    final @Nullable @BinaryName String unreadableName;

    /** Creates an UndeterminedNameException, which has no message, cause, or stack trace. */
    UndeterminedNameException() {
      this(null);
    }

    /**
     * Creates an UndeterminedNameException, which has no message, cause, or stack trace.
     *
     * @param unreadableName the binary name of an unreadable top-level class that the name being
     *     resolved denotes in its entirety, or null
     */
    UndeterminedNameException(@Nullable @BinaryName String unreadableName) {
      super(null, null, false, false);
      this.unreadableName = unreadableName;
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
   * Returns the {@link MemberName} for a guess that {@link #memberBinaryNameGuess} makes.
   *
   * @param binaryName the binary name of a class that is not an array, such as {@code p.B}
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} for which no member type is
   *     known
   * @return the guess at the binary name of the type that {@code identifiers} names
   */
  private static MemberName guessedMemberName(
      String binaryName, @Identifier String[] identifiers, int start) {
    return new MemberName(
        memberBinaryNameGuess(binaryName, identifiers, start),
        false,
        Arrays.asList(identifiers).subList(start, identifiers.length));
  }

  /**
   * Returns true if a binary name is a guess, and a class file shows that the guess is wrong: a
   * class whose binary name the guess spells is not the member type that the corresponding
   * identifier names. For example, the guess {@code p.B$Missing$N} for {@code p.B.Missing.N} is
   * wrong if {@code p.B$Missing} is a top-level class, even if that class declares a member type
   * {@code N}.
   *
   * @param name the binary name of a type
   * @return true if {@code name} is a guess that is known to be wrong; false if it is not a guess
   *     or if no class file contradicts it
   */
  @SuppressWarnings("signature") // removing `$` and an identifier from the end of a binary name
  private static boolean isKnownWrongGuess(MemberName name) {
    @BinaryName String binaryName = name.binaryName();
    List<@Identifier String> guessed = name.guessedIdentifiers();
    for (int i = guessed.size() - 1; i >= 0; i--) {
      String identifier = guessed.get(i);
      @BinaryName String ownerName = binaryName.substring(0, binaryName.length() - identifier.length() - 1);
      ClassFileInfo info = readClassFileInfo(binaryName);
      if (info != null
          && !(ownerName.equals(info.outerBinaryName()) && identifier.equals(info.simpleName()))) {
        return true;
      }
      binaryName = ownerName;
    }
    return false;
  }

  /**
   * Returns the binary name of the type that {@code identifiers} names, where {@code clazz} is the
   * type that the elements of {@code identifiers} before index {@code start} name. Each remaining
   * identifier names a member type, declared or inherited, of a class on the classpath, or one that
   * the stub file's declaration of that class declares. If an identifier names no member type of
   * the class that the preceding identifiers name, the result is that class's binary name followed
   * by the identifier and the ones after it, each preceded by {@code $}.
   *
   * <p>An inherited member type is a candidate only if it is accessible where the name is written,
   * as for {@link #classMemberType(Class, String, String, String, CompilationUnit)}.
   *
   * @param clazz a class on the classpath
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of {@code
   *     clazz}
   * @param usePackage the package in which the name is written, or null not to check whether an
   *     inherited member type is accessible there; the unnamed package is {@code ""}
   * @param cu the stub file's compilation unit in which the name is written, as for {@link
   *     #classMemberType}, or null
   * @return the binary name of the type that {@code identifiers} names, and whether that type is a
   *     member type that cannot be loaded, as for {@link #memberName}
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined, such as because an identifier names a member type that cannot be loaded and
   *     whose class file does not show the member type that the next identifier names
   */
  @SuppressWarnings("signature") // the name of a non-array class
  private MemberName classMemberBinaryName(
      Class<?> clazz,
      @Identifier String[] identifiers,
      int start,
      @Nullable String usePackage,
      @Nullable CompilationUnit cu) {
    for (int i = start; i < identifiers.length; i++) {
      Object nestedType = classMemberType(clazz, identifiers[i], usePackage, cu);
      if (nestedType instanceof TypeDeclaration<?> nestedDecl) {
        // A supertype of `clazz` that the stub file declares declares or inherits the member type.
        return memberName(nestedDecl, identifiers, i + 1, usePackage);
      } else if (nestedType instanceof Class<?> nestedClass) {
        clazz = nestedClass;
      } else if (nestedType instanceof JaifMemberType jaifMember) {
        return i + 1 == identifiers.length
            ? new MemberName(jaifMember.binaryName(), jaifMember.unloadable())
            : guessedMemberName(jaifMember.binaryName(), identifiers, i + 1);
      } else if (nestedType == null) {
        // The stub file's declaration of `clazz`, if any, can declare a member type that `clazz`
        // lacks.  A stub declaration that has the binary name of `clazz` but is declared
        // differently is unrelated to `clazz`, so the search continues past it.
        Class<?> owner = clazz;
        TypeDeclaration<?> stubDecl =
            stubDeclarationOfBinaryName(cu, owner.getName(), decl -> classpathClass(decl) == owner);
        TypeDeclaration<?> stubMember =
            stubDecl == null ? null : memberTypeDeclaration(stubDecl, identifiers[i]);
        if (stubMember != null) {
          return memberName(stubMember, identifiers, i + 1, usePackage);
        }
        return guessedMemberName(clazz.getName(), identifiers, i);
      } else if (nestedType instanceof UnloadableMemberType unloadable) {
        // `clazz` declares the member type, so the name denotes it, and a later import must not
        // supply the name.  Its binary name is known, though it cannot be loaded.
        MemberChainPrefix prefix = unloadableMemberChainPrefix(unloadable, identifiers, i + 1);
        Class<?> loaded = prefix.loaded();
        if (loaded == null) {
          return new MemberName(prefix.binaryName(), true);
        }
        // Search the member types of `loaded` for the identifiers after the prefix.
        clazz = loaded;
        i = prefix.end() - 1;
      } else {
        Object successor = unloadableMemberTypeSuccessor(clazz, identifiers, i);
        if (successor instanceof Class<?> successorClass) {
          clazz = successorClass;
          i++;
        } else if (successor != null) {
          // `successor` is the binary name of the type that `identifiers` names, a member type that
          // cannot be loaded.
          return new MemberName((@BinaryName String) successor, true);
        } else {
          // Whether `identifiers[i]` names a member type of `clazz` cannot be determined.
          throw new UndeterminedNameException();
        }
      }
    }
    return new MemberName(clazz.getName(), false);
  }

  /**
   * Continues a search for the type that {@code identifiers} names past a member type that a class
   * on the classpath declares but that cannot be loaded, such as because a class that it depends on
   * is not on the classpath. Like any declared member type, it hides the member types of the same
   * name in the supertypes of the class that declares it. A member type of it can be loaded even if
   * it cannot.
   *
   * <p>The member type is the one that {@code identifiers[i]} names if the class file of {@code
   * clazz} lists a member type of that name and no class with that member type's binary name can be
   * loaded. If {@code identifiers[i]} is the last identifier, then the result is that member type's
   * binary name. Otherwise, the result is the member type, named by {@code identifiers[i + 1]}, of
   * that member type, if the class with its binary name can be loaded and is in the nest of {@code
   * clazz} (JVMS 5.4.4). A top-level class whose name contains {@code $} is not in that nest. A
   * member type that the unloadable member type inherits cannot be found, because its supertypes
   * cannot be read.
   *
   * @param clazz a class on the classpath
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param i the index of the element of {@code identifiers} that names a member type of {@code
   *     clazz}, whose search found no member type nor established that there is none
   * @return the binary name of the type that {@code identifiers} names if {@code identifiers[i]} is
   *     the last identifier, the class that {@code identifiers[i + 1]} names otherwise, or null if
   *     it cannot be determined
   */
  @SuppressWarnings("signature") // a binary name, `$`, and an identifier
  private static @Nullable Object unloadableMemberTypeSuccessor(
      Class<?> clazz, @Identifier String[] identifiers, int i) {
    try {
      if (!declaresMemberTypeNamed(clazz, identifiers[i])) {
        return null;
      }
      @BinaryName String memberName = clazz.getName() + "$" + identifiers[i];
      if (loadClass(memberName) != null) {
        // The class with the member type's binary name can be loaded, but the search did not
        // confirm that it is the member type.
        return null;
      }
      if (i + 1 == identifiers.length) {
        return memberName;
      }
      Class<?> successor = loadClass(memberName + "$" + identifiers[i + 1]);
      if (successor == null) {
        return null;
      }
      // Validating the nest host of `successor` loads the nest host, but not the class that
      // declares `successor`.  If `successor` names no valid nest host, then it is its own nest
      // host.
      Class<?> nestHost = successor.getNestHost();
      return nestHost != successor && nestHost == clazz.getNestHost() ? successor : null;
    } catch (LinkageError | SecurityException e) {
      return null;
    }
  }

  /**
   * Returns the binary name of the type that {@code identifiers} names, as {@link
   * #classMemberBinaryName} does, but only if the search finds a member type, declared in the stub
   * file or on the classpath, for each identifier from index {@code start} on. Unlike {@link
   * #classMemberBinaryName}, this method does not return a guess. A guess could be the binary name
   * of an unrelated type, such as a top-level type {@code p.Sub$Missing} for {@code Sub.Missing}. A
   * member annotation interface that the input JAIF file defines also counts as found.
   *
   * @param clazz a class on the classpath
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of {@code
   *     clazz}
   * @param usePackage the package in which the name is written, as for {@link
   *     #classMemberBinaryName}
   * @param cu the stub file's compilation unit in which the name is written, as for {@link
   *     #classMemberBinaryName}, or null
   * @return the binary name of the type that {@code identifiers} names, and whether that type is a
   *     member type that cannot be loaded, as for {@link #memberName}; or null if an identifier
   *     names no member type that the search finds
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined, as for {@link #memberFoundBinaryName}
   */
  @SuppressWarnings("signature") // the name of a non-array class
  private @Nullable MemberName classMemberFoundBinaryName(
      Class<?> clazz,
      @Identifier String[] identifiers,
      int start,
      @Nullable String usePackage,
      @Nullable CompilationUnit cu) {
    for (int i = start; i < identifiers.length; i++) {
      Object nestedType = classMemberType(clazz, identifiers[i], usePackage, cu);
      if (nestedType instanceof TypeDeclaration<?> nestedDecl) {
        return memberFoundBinaryName(nestedDecl, identifiers, i + 1, usePackage);
      } else if (nestedType instanceof Class<?> nestedClass) {
        clazz = nestedClass;
      } else if (nestedType instanceof JaifMemberType jaifMember) {
        return jaifFoundBinaryName(jaifMember.binaryName(), identifiers, i + 1);
      } else if (nestedType == null) {
        // The stub file's declaration of `clazz`, if any, can declare a member type that `clazz`
        // lacks.  A stub declaration that has the binary name of `clazz` but is declared
        // differently is unrelated to `clazz`, so the search continues past it.
        Class<?> owner = clazz;
        TypeDeclaration<?> stubDecl =
            stubDeclarationOfBinaryName(cu, owner.getName(), decl -> classpathClass(decl) == owner);
        TypeDeclaration<?> stubMember =
            stubDecl == null ? null : memberTypeDeclaration(stubDecl, identifiers[i]);
        if (stubMember != null) {
          return memberFoundBinaryName(stubMember, identifiers, i + 1, usePackage);
        }
        // The input JAIF file might define the member type.
        return jaifFoundBinaryName(clazz.getName(), identifiers, i);
      } else if (nestedType instanceof UnloadableMemberType unloadable) {
        MemberChainPrefix prefix = unloadableMemberChainPrefix(unloadable, identifiers, i + 1);
        Class<?> loaded = prefix.loaded();
        if (loaded == null) {
          return new MemberName(prefix.binaryName(), true);
        }
        // Search the member types of `loaded` for the identifiers after the prefix.
        clazz = loaded;
        i = prefix.end() - 1;
      } else {
        Object successor = unloadableMemberTypeSuccessor(clazz, identifiers, i);
        if (successor instanceof Class<?> successorClass) {
          clazz = successorClass;
          i++;
        } else if (successor != null) {
          return new MemberName((@BinaryName String) successor, true);
        } else {
          throw new UndeterminedNameException();
        }
      }
    }
    return new MemberName(clazz.getName(), false);
  }

  /**
   * Returns {@code binaryName} followed by the elements of {@code identifiers} from index {@code
   * start} on, each preceded by {@code $}, if that is {@code binaryName} itself or an annotation
   * interface that the input JAIF file defines as that member type, as for {@link #isJaifMember};
   * otherwise returns null.
   *
   * @param binaryName the binary name of a type that the elements of {@code identifiers} before
   *     index {@code start} name
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} to append
   * @return the binary name of the type that {@code identifiers} names, if the input JAIF file
   *     defines it, or null. The type is not known to be a member type that the classpath declares
   *     but that cannot be loaded.
   */
  private @Nullable MemberName jaifFoundBinaryName(
      @BinaryName String binaryName, @Identifier String[] identifiers, int start) {
    if (start == identifiers.length) {
      return new MemberName(binaryName, false);
    }
    return isJaifMember(binaryName, identifiers, start)
        ? new MemberName(memberBinaryNameGuess(binaryName, identifiers, start), false)
        : null;
  }

  /**
   * Returns the binary name of the type that {@code identifiers} names, as {@link #memberName}
   * does, but only if the search finds a member type, declared in the stub file or on the
   * classpath, for each identifier from index {@code start} on, as for {@link
   * #classMemberFoundBinaryName}.
   *
   * @param declaration a type declaration in the stub file
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of {@code
   *     declaration}
   * @param usePackage the package in which the name is written, as for {@link #memberName}
   * @return the binary name of the type that {@code identifiers} names, and whether that type is a
   *     member type that cannot be loaded, as for {@link #memberName}; or null if an identifier
   *     names no member type that the search finds. If the classpath counterpart of a stub
   *     declaration cannot be linked (see {@link #unlinkableClasspathClasses}), then a loadable
   *     class counts as a member type of it if the class file of the counterpart or of the class
   *     itself says so.
   * @throws UndeterminedNameException if whether an identifier names a member type cannot be
   *     determined, as for {@link #unloadableMemberChainPrefix}
   */
  private @Nullable MemberName memberFoundBinaryName(
      TypeDeclaration<?> declaration,
      @Identifier String[] identifiers,
      int start,
      @Nullable String usePackage) {
    if (start == identifiers.length) {
      return new MemberName(qualifiedStubBinaryName(declaration), false);
    }
    Object nestedType = memberType(declaration, identifiers[start], usePackage);
    // True if only the binary name of a class file indicates that the name denotes a member type.
    boolean onlyByBinaryName =
        nestedType instanceof UndeterminedMemberType
            && isMemberTypeOfUnlinkableClass(declaration, identifiers[start]);
    if (nestedType instanceof TypeDeclaration<?> nestedDecl) {
      return memberFoundBinaryName(nestedDecl, identifiers, start + 1, usePackage);
    } else if (nestedType instanceof Class<?> nestedClass) {
      return classMemberFoundBinaryName(
          nestedClass,
          identifiers,
          start + 1,
          usePackage,
          declaration.findCompilationUnit().orElse(null));
    } else if (nestedType instanceof UndeterminedMemberType && !onlyByBinaryName) {
      throw new UndeterminedNameException();
    } else if (nestedType instanceof JaifMemberType jaifMember) {
      return jaifFoundBinaryName(jaifMember.binaryName(), identifiers, start + 1);
    } else if (nestedType instanceof UnloadableMemberType unloadable) {
      // The classpath class declares the member type, so the name denotes it, and a later import
      // must not supply the name.  Its binary name is known, but its member types can be
      // determined only from its class file.
      MemberChainPrefix prefix = unloadableMemberChainPrefix(unloadable, identifiers, start + 1);
      Class<?> loaded = prefix.loaded();
      if (loaded == null) {
        return new MemberName(prefix.binaryName(), true);
      }
      return classMemberFoundBinaryName(
          loaded,
          identifiers,
          prefix.end(),
          usePackage,
          declaration.findCompilationUnit().orElse(null));
    }
    // `memberType` returned null, or `onlyByBinaryName` is true.  The input JAIF file might define
    // the member type.
    MemberName jaifName =
        jaifFoundBinaryName(qualifiedStubBinaryName(declaration), identifiers, start);
    if (jaifName != null) {
      return jaifName;
    }
    if (unlinkableClasspathClasses.contains(declaration)) {
      // The classpath counterpart of `declaration` cannot be linked, so `memberType` found only a
      // member type that the counterpart's class file is known to list.  If that class file could
      // not be read, then the class file of the member type might show that the counterpart
      // declares it; then a later import must not supply the name.
      String ownerBinaryName = qualifiedStubBinaryName(declaration);
      @SuppressWarnings("signature") // a binary name, `$`, and an identifier
      @ClassGetName String candidateName = ownerBinaryName + "$" + identifiers[start];
      Class<?> candidate = loadClass(candidateName);
      if (candidate != null) {
        // An unrelated class, such as a top-level class whose name contains `$`, can have the
        // binary name of the member type.
        Boolean isMember = isMemberTypeOf(candidate, ownerBinaryName, identifiers[start]);
        if (isMember == null) {
          throw new UndeterminedNameException();
        } else if (isMember) {
          return classMemberFoundBinaryName(
              candidate,
              identifiers,
              start + 1,
              usePackage,
              declaration.findCompilationUnit().orElse(null));
        }
      } else if (onlyByBinaryName) {
        // The class with the binary name of the member type exists but cannot be loaded.
        throw new UndeterminedNameException();
      }
    }
    return null;
  }

  /**
   * A prefix of a type name whose last identifier names a member type that a class on the classpath
   * declares; the result of {@link #unloadableMemberChainPrefix}.
   *
   * @param binaryName the binary name of the type that the prefix names
   * @param loaded the class whose binary name is {@code binaryName}, or null if it cannot be loaded
   * @param end the number of identifiers in the prefix
   */
  private record MemberChainPrefix(
      @BinaryName String binaryName, @Nullable Class<?> loaded, int end) {}

  /**
   * Returns the longest prefix of a type name that names a member type that cannot be loaded or a
   * series of such member types, followed by at most one member type that can be loaded, as {@link
   * #unloadableMemberChainPrefix(String, String[], int)} does.
   *
   * @param unloadable the member type that the elements of {@code identifiers} before index {@code
   *     start} name
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of {@code
   *     unloadable}; greater than 0
   * @return the prefix, as {@link #unloadableMemberChainPrefix(String, String[], int)} returns it
   * @throws UndeterminedNameException if {@code start} is less than the length of {@code
   *     identifiers} and the class file with the binary name of {@code unloadable} is absent or is
   *     that of another class, such as a top-level class whose name contains {@code $}; or as
   *     {@link #unloadableMemberChainPrefix(String, String[], int)} does
   */
  private static MemberChainPrefix unloadableMemberChainPrefix(
      UnloadableMemberType unloadable, @Identifier String[] identifiers, int start) {
    @BinaryName String binaryName = unloadable.binaryName();
    if (start < identifiers.length
        && !isMemberTypeClassFile(
            readClassFileInfo(binaryName), binaryName, identifiers[start - 1])) {
      throw new UndeterminedNameException();
    }
    return unloadableMemberChainPrefix(binaryName, identifiers, start);
  }

  /**
   * Returns true if a class file is that of the member type that its binary name suggests, rather
   * than that of an unrelated class, such as a top-level class whose name contains {@code $}.
   *
   * @param info what the class file for {@code binaryName} shows, or null if it cannot be read
   * @param binaryName the binary name of a member type
   * @param simpleName the simple name of the member type
   * @return true if {@code info} describes a member type named {@code simpleName} whose binary name
   *     is {@code binaryName}
   */
  private static boolean isMemberTypeClassFile(
      @Nullable ClassFileInfo info, @BinaryName String binaryName, @Identifier String simpleName) {
    return info != null
        && simpleName.equals(info.simpleName())
        && binaryName.equals(info.outerBinaryName() + "$" + simpleName);
  }

  /**
   * Returns the longest prefix of a type name that names a member type that cannot be loaded or a
   * series of such member types, followed by at most one member type that can be loaded. The
   * elements of {@code identifiers} before index {@code start} name a member type that a class on
   * the classpath declares but that cannot be loaded, whose binary name is {@code binaryName}.
   *
   * <p>The member types of a class that cannot be loaded cannot be searched, but the InnerClasses
   * attribute of its class file lists the member types that it declares. Each identifier from index
   * {@code start} on must name a member type that the class that the preceding identifiers name
   * declares according to that list. A member type that the class does not declare is not known
   * either to exist or not: the class might inherit it from a supertype that cannot be read. The
   * search stops at the first member type that can be loaded, whose member types the caller
   * searches as for any other class on the classpath.
   *
   * <p>A class file whose binary name has a {@code $} is not assumed to be the member type; for
   * example, {@code p.Outer$Inner$Deep} could be an unrelated top-level class. The list of the
   * declaring class confirms that the member type exists, and its binary name is that of the
   * declaring class, {@code $}, and its simple name (JLS 13.1). A class with that binary name that
   * can be loaded, possibly from another classpath entry, is the member type only if its own class
   * file names the declaring class as its outer class, with that simple name.
   *
   * @param binaryName the binary name of a member type that a class on the classpath declares, but
   *     that cannot be loaded
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param start the index of the first element of {@code identifiers} that is a member of the
   *     class whose binary name is {@code binaryName}
   * @return the prefix: the type that all the identifiers name if each from index {@code start} on
   *     names a member type that cannot be loaded, and otherwise the first member type that can be
   *     loaded
   * @throws UndeterminedNameException if the class file of a member type that cannot be loaded
   *     cannot be read, if it is that of another class, if it does not list the member type that
   *     the next identifier names or lists it with a simple name that disagrees with its binary
   *     name, or if the class file of the class that can be loaded does not confirm that it is that
   *     member type
   */
  private static MemberChainPrefix unloadableMemberChainPrefix(
      @BinaryName String binaryName, @Identifier String[] identifiers, int start) {
    for (int i = start; i < identifiers.length; i++) {
      ClassFileInfo info = readClassFileInfo(binaryName);
      if (info == null
          || (i > start && !isMemberTypeClassFile(info, binaryName, identifiers[i - 1]))
          || info.memberTypes().misnamed().contains(identifiers[i])
          || !info.memberTypes().accessFlags().containsKey(identifiers[i])) {
        throw new UndeterminedNameException();
      }
      @SuppressWarnings("signature") // a binary name, `$`, and an identifier
      @BinaryName String nestedBinaryName = binaryName + "$" + identifiers[i];
      @BinaryName String ownerBinaryName = binaryName;
      binaryName = nestedBinaryName;
      Class<?> loaded;
      try {
        loaded = loadClass(binaryName);
      } catch (ClassFormatError e) {
        // The class file cannot be read, such as because its version is too new for this JVM.
        loaded = null;
      }
      if (loaded != null) {
        // The loaded class has the member type's binary name, but it might be an unrelated class,
        // such as a top-level class whose name contains `$`, perhaps from another classpath entry
        // than the class file of the owner.  Its own class file confirms that it is the member
        // type, without loading the class that declares it, which cannot be loaded.
        if (!Boolean.TRUE.equals(isMemberTypeOf(loaded, ownerBinaryName, identifiers[i]))) {
          throw new UndeterminedNameException();
        }
        return new MemberChainPrefix(binaryName, loaded, i + 1);
      }
    }
    return new MemberChainPrefix(binaryName, null, identifiers.length);
  }

  /**
   * Returns true if the class file of a class on the classpath shows that the simple name of the
   * class is not the given identifier. A name that denotes a type ends with the type's simple name,
   * so such a class is not the type that a name ending with {@code identifier} denotes, even if its
   * binary name is the one that the converter computed for the name. For example, a top-level class
   * {@code p.B$Missing}, whose simple name is {@code B$Missing}, is not the type that {@code
   * p.B.Missing} denotes. Such a binary name is a guess, made after an identifier for which no
   * member type is known.
   *
   * <p>This method reads the class file rather than calling {@link Class#getSimpleName}, which
   * loads the class that declares {@code clazz}, and so fails if that class cannot be loaded.
   *
   * @param clazz a class on the classpath
   * @param identifier the last identifier of a name that might denote {@code clazz}
   * @return true if the class file of {@code clazz} shows that its simple name is not {@code
   *     identifier}; false if its simple name is {@code identifier} or if its class file cannot be
   *     read
   */
  private static boolean isKnownNotSimpleName(Class<?> clazz, @Identifier String identifier) {
    ClassFileInfo info = readClassFileInfo(clazz);
    if (info == null) {
      return false;
    }
    String simpleName =
        info.nested()
            ? info.simpleName()
            : clazz.getName().substring(clazz.getName().lastIndexOf('.') + 1);
    return !identifier.equals(simpleName);
  }

  /**
   * Returns true if a class on the classpath is, according to its own class file, the member type
   * named {@code identifier} of the class with the given binary name. Unlike {@link
   * Class#getDeclaringClass}, this method does not load the declaring class, so it succeeds even if
   * the declaring class cannot be linked.
   *
   * @param c a class on the classpath
   * @param ownerBinaryName the binary name of a class
   * @param identifier the simple name of a member type
   * @return true if {@code c} is the member type named {@code identifier} of the class with binary
   *     name {@code ownerBinaryName}, false if not, or null if the class file of {@code c} cannot
   *     be read
   */
  private static @Nullable Boolean isMemberTypeOf(
      Class<?> c, @BinaryName String ownerBinaryName, @Identifier String identifier) {
    ClassFileInfo info = readClassFileInfo(c);
    return info == null
        ? null
        : ownerBinaryName.equals(info.outerBinaryName()) && identifier.equals(info.simpleName());
  }

  /**
   * Returns true if a class on the classpath is a top-level class: neither a member type nor a
   * local or anonymous class. A class whose binary name contains {@code $} can be either.
   *
   * @param clazz a class on the classpath
   * @return true if {@code clazz} is a top-level class, false if it is not or if the class that
   *     declares or encloses it cannot be loaded or read
   */
  private static boolean isTopLevelClass(Class<?> clazz) {
    try {
      return clazz.getDeclaringClass() == null && clazz.getEnclosingClass() == null;
    } catch (LinkageError | SecurityException e) {
      // The class that declares or encloses `clazz` is not on the classpath or cannot be loaded,
      // such as because its class file is malformed or its version is too new for this JVM; the
      // class files of `clazz` and of that class disagree about whether `clazz` is nested; or the
      // class loader refuses to load that class.  `clazz` is apparently nested, so do not treat it
      // as a top-level class.
      return false;
    }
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
    /** The usual value. */
    INSTANCE,
    /**
     * The result of a search whose only candidate is a member type that cannot be loaded, but whose
     * access flags show that it is a protected member type of a class in a package other than the
     * one in which the name is written. As for a loadable one (see {@link
     * #isProtectedInOtherPackage}), a search for an inherited member type continues past it, and a
     * search that finds another candidate returns that one. A search that finds no other candidate
     * returns this value, which is undetermined.
     */
    PROTECTED_FALLBACK
  }

  /**
   * The result of {@link #stubCounterpartMemberType} for a class on the classpath that the stub
   * file does not declare.
   */
  private enum NoStubCounterpart {
    /** The only value. */
    INSTANCE
  }

  /**
   * The result of a search by {@link #inheritedMemberType} that found no member type, but that
   * passed a supertype that is in {@link #unlinkableClasspathClasses} and so might declare one. It
   * is distinct from null so that a search of a subtype treats a member type that it finds in a
   * later supertype as undetermined. It is distinct from {@link UndeterminedMemberType} so that, if
   * no supertype yields a member type, an enclosing scope or an import can supply the name.
   */
  private enum SkippedUnlinkableSupertype {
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
   * <p>If {@code usePackage} is non-null, then an inherited member type is a candidate only if it
   * is also accessible in {@code usePackage}, where the name is written (JLS 6.6.1). As in javac,
   * an inherited member type that is not accessible there hides the member types of the same name
   * in the supertypes of the class that declares it, but not those of another supertype. A
   * protected member type of a class in another package is accessible only in a subclass of that
   * class (JLS 6.6.2), and the converter does not track the class in which a name is written. So
   * such a member type is the result only if no other candidate is found. In a subclass, a name
   * that also has another candidate would be ambiguous.
   *
   * <p>For each supertype of {@code clazz} that the stub file declares, the search uses the stub
   * file's declaration, as for a supertype that a stub declaration names, so that the stub file's
   * declarations take precedence. A stub declaration that is declared differently than the
   * supertype, such as a member type {@code p.Outer.Base} for a top-level class {@code
   * p.Outer$Base}, is unrelated to the supertype, so the search uses the supertype instead.
   *
   * @param clazz a class on the classpath
   * @param identifier the simple name of a member type
   * @param subclassPackage the package of every subclass along the inheritance path that inherits
   *     the member types of {@code clazz}, {@link #MIXED_PACKAGES} if they are not all in one
   *     package, or null if {@code clazz} is the type whose member is sought; the unnamed package
   *     is {@code ""}
   * @param usePackage the package in which the name of the member type is written, or null not to
   *     check whether an inherited member type is accessible there; the unnamed package is {@code
   *     ""}
   * @param cu a compilation unit of the stub file, such as the one in which the name of the member
   *     type is written, or null. The search for the stub declaration of a supertype of {@code
   *     clazz} considers {@code cu} first, as {@link #stubDeclarationOfBinaryName(CompilationUnit,
   *     String)} does. Only {@code cu} can supply a stub declaration in the unnamed package, or one
   *     that a converter that the {@linkplain #ToIndexFileConverter(PackageDeclaration, List,
   *     AScene, Map) public constructor} creates considers.
   * @return the member type named {@code identifier}: a {@link TypeDeclaration} if the stub file
   *     declares it, a {@link Class} if it is on the classpath, an {@link UnloadableMemberType} if
   *     {@code subclassPackage} is null and {@code clazz} declares it but it cannot be loaded, a
   *     {@link JaifMemberType} if only the input JAIF file defines it, null if there is none, or
   *     {@link UndeterminedMemberType#INSTANCE} if it cannot be determined
   */
  private @Nullable Object classMemberType(
      Class<?> clazz,
      @Identifier String identifier,
      @Nullable String subclassPackage,
      @Nullable String usePackage,
      @Nullable CompilationUnit cu) {
    return classMemberType(clazz, identifier, subclassPackage, usePackage, cu, false);
  }

  /**
   * Returns the member type named {@code identifier} that a class on the classpath declares or
   * inherits, as {@link #classMemberType(Class, String, String, String, CompilationUnit)} does. If
   * {@code staticOnly} is true, then an inherited member type that is not static is not a
   * candidate, as for a static import, which imports only static members (JLS 7.5.3, 7.5.4). Like
   * an inherited member type that is not accessible in {@code usePackage}, such a member type hides
   * the member types of the same name in the supertypes of the class that declares it, but not
   * those of another supertype.
   *
   * @param clazz a class on the classpath
   * @param identifier the simple name of a member type
   * @param subclassPackage as for {@link #classMemberType(Class, String, String, String,
   *     CompilationUnit)}
   * @param usePackage as for {@link #classMemberType(Class, String, String, String,
   *     CompilationUnit)}
   * @param cu as for {@link #classMemberType(Class, String, String, String, CompilationUnit)}
   * @param staticOnly true to skip an inherited member type that is not static
   * @return the member type named {@code identifier}, as for {@link #classMemberType(Class, String,
   *     String, String, CompilationUnit)}
   */
  private @Nullable Object classMemberType(
      Class<?> clazz,
      @Identifier String identifier,
      @Nullable String subclassPackage,
      @Nullable String usePackage,
      @Nullable CompilationUnit cu,
      boolean staticOnly) {
    List<Class<?>> worklist = new ArrayList<>();
    // For each element of `worklist`, the package of every class on the inheritance path from
    // `clazz` to it, excluding the element itself, as for `subclassPackage`.
    List<@Nullable String> pathPackages = new ArrayList<>();
    Set<Class<?>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    worklist.add(clazz);
    pathPackages.add(subclassPackage);
    // The first inherited candidate that is a protected member type of a class in a package other
    // than `usePackage`, or null if there is none.  It is the result if there is no other
    // candidate.
    Object protectedCandidate = null;
    // A class is reached only along the chain of superclasses, which is unique, so the first path
    // to a class is the only one.  An interface may be reached along several paths, but its member
    // types are public, so the path does not matter.
    for (int i = 0; i < worklist.size(); i++) {
      Class<?> c = worklist.get(i);
      String pathPackage = pathPackages.get(i);
      if (!seen.add(c)) {
        continue;
      }
      if (pathPackage != null) {
        // The stub file's declaration of `c`, if any, takes precedence.
        Object stubResult =
            stubCounterpartMemberType(cu, c, identifier, pathPackage, usePackage, staticOnly);
        if (stubResult != NoStubCounterpart.INSTANCE) {
          if (stubResult != null) {
            if (!isProtectedFallback(stubResult, usePackage)) {
              return stubResult;
            }
            if (protectedCandidate == null) {
              protectedCandidate = stubResult;
            }
          }
          // The search of the stub declaration of `c` covered the supertypes of `c` too.
          continue;
        }
      }
      try {
        String cPackage = c.getPackageName();
        boolean packagePrivateInherited = pathPackage == null || pathPackage.equals(cPackage);
        Class<?> nestedType = declaredMemberType(c, identifier);
        if (nestedType != null) {
          if (pathPackage == null) {
            return nestedType;
          }
          if (isInheritedMemberType(c, nestedType, packagePrivateInherited)
              && (usePackage == null || isMemberTypeAccessible(c, nestedType, usePackage))
              && (!staticOnly || isStaticMemberType(nestedType))) {
            if (!isProtectedFallback(nestedType, usePackage)) {
              return nestedType;
            }
            if (protectedCandidate == null) {
              protectedCandidate = nestedType;
            }
          }
          // A member type that `c` declares hides every member type of the same name in the
          // supertypes of `c`, even if it is not inherited, not accessible, or not static (JLS
          // 8.5).
          continue;
        }
        // A member annotation interface that the input JAIF file defines as a member of `c` hides
        // them too.  It is treated as public, so it is inherited and accessible.
        JaifMemberType jaifMember = jaifMemberType(c.getName(), identifier);
        if (jaifMember != null) {
          return jaifMember;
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
          // The member type is the one sought, but it cannot be loaded.  Null would mean that `c`
          // declares no such member type, which would let a later import on demand supply a type
          // of the same name.  Its binary name is that of `c`, `$`, and its simple name (JLS 13.1).
          @SuppressWarnings("signature") // a binary name, `$`, and an identifier
          @BinaryName String binaryName = c.getName() + "$" + identifier;
          return new UnloadableMemberType(binaryName, e.accessFlags);
        }
        if (e.isKnownNotInherited(c, pathPackage.equals(c.getPackageName()))
            || (usePackage != null && e.isKnownInaccessible(c, usePackage))
            || (staticOnly && e.isKnownNonStatic(c))) {
          // The class file of `c` shows that the member type, such as a private one, is not
          // inherited along the path, that it is not accessible where the name is written, or that
          // it is not static when only a static one is sought, as for a loadable member type above.
          // It hides the member types of the same name in the supertypes of `c`, but not those of
          // the other types in `worklist`.
          continue;
        }
        if (usePackage != null && e.isKnownProtectedInOtherPackage(c, usePackage)) {
          // As for a loadable member type above, the member type is a candidate only if there is
          // no other candidate.  It hides the member types of the same name in the supertypes of
          // `c`.  If it is the only candidate, then the result is undetermined.
          if (protectedCandidate == null) {
            protectedCandidate = UndeterminedMemberType.PROTECTED_FALLBACK;
          }
          continue;
        }
        // Otherwise, whether the member type is inherited along the path and accessible where the
        // name is written cannot be determined.  If it is, then it is the member type that
        // `identifier` names, or the name is ambiguous; if it is not, then a member type of another
        // supertype can be inherited instead.  Continuing the search with the other types in
        // `worklist` could therefore return a member type that is not the one that `identifier`
        // names.
        return UndeterminedMemberType.INSTANCE;
      }
    }
    return protectedCandidate;
  }

  /**
   * Returns the member type named {@code identifier} that a class on the classpath declares or
   * inherits, as {@link #classMemberType(Class, String, String, String, CompilationUnit)} does for
   * a null {@code subclassPackage}. If the search passes a supertype that cannot be linked and that
   * might declare the member type, then a member type that the search finds later is undetermined.
   *
   * @param clazz a class on the classpath
   * @param identifier the simple name of a member type
   * @param usePackage the package in which the name of the member type is written, as for {@link
   *     #classMemberType(Class, String, String, String, CompilationUnit)}, or null
   * @param cu a compilation unit of the stub file, as for {@link #classMemberType(Class, String,
   *     String, String, CompilationUnit)}, or null
   * @return the member type named {@code identifier}, as {@link #classMemberType(Class, String,
   *     String, String, CompilationUnit)} returns it
   */
  private @Nullable Object classMemberType(
      Class<?> clazz,
      @Identifier String identifier,
      @Nullable String usePackage,
      @Nullable CompilationUnit cu) {
    boolean enclosingSkippedUnlinkable = skippedUnlinkable;
    skippedUnlinkable = false;
    try {
      Object result = classMemberType(clazz, identifier, null, usePackage, cu);
      // A supertype that the search passed might declare a member type named `identifier`.
      return result != null && skippedUnlinkable ? UndeterminedMemberType.INSTANCE : result;
    } finally {
      skippedUnlinkable = enclosingSkippedUnlinkable;
    }
  }

  /**
   * Thrown when a class on the classpath declares a member type, according to the class's class
   * file, but the member type cannot be loaded, such as because its class file is missing or
   * malformed or because a class that it depends on is not on the classpath.
   */
  private static class UnloadableMemberTypeException extends Exception {
    /** Unique identifier for serialization. */
    private static final long serialVersionUID = 20261204L;

    /**
     * The access flags of the member type, from the InnerClasses attribute of the class file of the
     * class that declares it, or null if they are unknown.
     */
    final @Nullable Integer accessFlags;

    /**
     * Creates an UnloadableMemberTypeException.
     *
     * @param accessFlags the access flags of the member type, from the InnerClasses attribute of
     *     the class file of the class that declares it, or null if they are unknown
     */
    UnloadableMemberTypeException(@Nullable Integer accessFlags) {
      super();
      this.accessFlags = accessFlags;
    }

    /**
     * Returns true if the access flags of the member type show that it is not inherited along an
     * inheritance path, as {@link #isInheritedMemberType(Class, int, boolean)} determines. Returns
     * false if it is inherited or if its access flags are unknown.
     *
     * @param c the class that declares the member type, or null if it cannot be linked
     * @param packagePrivateInherited whether a package-private member type of {@code c} is
     *     inherited along the inheritance path
     * @return true if the member type is known not to be inherited along the inheritance path
     */
    boolean isKnownNotInherited(@Nullable Class<?> c, boolean packagePrivateInherited) {
      return accessFlags != null && !isInheritedMemberType(c, accessFlags, packagePrivateInherited);
    }

    /**
     * Returns true if the access flags of the member type show that it is not accessible in the
     * given package, as {@link #isMemberTypeAccessible(Class, int, String)} determines. Returns
     * false if it is accessible or if its access flags are unknown.
     *
     * @param c the class that declares the member type
     * @param usePackage the package in which the name of the member type is written; the unnamed
     *     package is {@code ""}
     * @return true if the member type is known not to be accessible in {@code usePackage}
     */
    boolean isKnownInaccessible(Class<?> c, String usePackage) {
      return accessFlags != null && !isMemberTypeAccessible(c, accessFlags, usePackage);
    }

    /**
     * Returns true if the access flags of the member type show that it is a protected member type
     * of a class, not an interface, in a package other than the given one, as {@link
     * #isProtectedInOtherPackage} determines for a loadable member type. Returns false if they show
     * otherwise or if they are unknown.
     *
     * @param c the class that declares the member type
     * @param usePackage the package in which the name of the member type is written; the unnamed
     *     package is {@code ""}
     * @return true if the member type is known to be a protected member type of a class in a
     *     package other than {@code usePackage}
     */
    boolean isKnownProtectedInOtherPackage(Class<?> c, String usePackage) {
      return accessFlags != null
          && (accessFlags & java.lang.reflect.Modifier.PROTECTED) != 0
          && !c.isInterface()
          && !c.getPackageName().equals(usePackage);
    }

    /**
     * Returns true if the access flags of the member type show that it is not static, as {@link
     * ToIndexFileConverter#isKnownNonStatic(Class, Integer)} determines.
     *
     * @param c the class that declares the member type
     * @return true if the member type is known not to be static
     */
    boolean isKnownNonStatic(Class<?> c) {
      return ToIndexFileConverter.isKnownNonStatic(c, accessFlags);
    }
  }

  /**
   * Returns true if the {@code inner_class_access_flags} of a member type show that it is not
   * static. A member interface, enum, record, or annotation interface is implicitly static, and the
   * compiler records it as static, as is every member type of an interface (JLS 8.5.1, 9.5).
   *
   * @param c the class that declares the member type, or null if it cannot be linked
   * @param accessFlags the access flags of the member type, from the InnerClasses attribute of the
   *     class file of the class that declares it, or null if they are unknown
   * @return true if the member type is known not to be static; false if it is static or if its
   *     access flags are unknown
   */
  private static boolean isKnownNonStatic(@Nullable Class<?> c, @Nullable Integer accessFlags) {
    return accessFlags != null
        && !(c != null && c.isInterface())
        && (accessFlags
                & (java.lang.reflect.Modifier.STATIC | java.lang.reflect.Modifier.INTERFACE))
            == 0;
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
   *     it; or if no class with the member type's binary name is a member type of {@code c}, and
   *     neither the class file of {@code c} nor the member types of {@code c} can be read, so that
   *     whether {@code c} declares a member type named {@code identifier} cannot be determined; or
   *     if no class with the member type's binary name is a member type of {@code c}, and a member
   *     type that {@code c} lists has a simple name that disagrees with its binary name, as for
   *     {@link #declaresMemberTypeNamed}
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
      // so the member types that `c` lists decide whether `c` declares a member type named
      // `identifier`.
      candidate = null;
    }
    // A class file with the member type's binary name need not be that of a member type of `c`;
    // it can be that of an unrelated class, such as a top-level class whose name contains `$`, or
    // a member type of a member type of `c`, such as `c$A$B` for the identifier `A$B`.
    SecurityException refusedCandidate = null;
    LinkageError unreadableCandidate = null;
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
    if (candidate == null) {
      // `c` declares the member type, which hides the member types of the same name in the
      // supertypes of `c` (JLS 8.5), so the caller must not search them.
      DeclaredMemberTypes memberTypes = readDeclaredMemberTypeNames(c);
      throw new UnloadableMemberTypeException(
          memberTypes == null ? null : memberTypes.accessFlags().get(identifier));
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
   *     c} cannot be loaded, so that whether {@code c} declares a member type named {@code
   *     identifier} cannot be determined; or if a member type of {@code c} whose simple name or
   *     binary name ends with {@code identifier} has a simple name that disagrees with its binary
   *     name, so that which member type, if any, {@code identifier} names cannot be determined
   */
  private static boolean declaresMemberTypeNamed(Class<?> c, @Identifier String identifier) {
    DeclaredMemberTypes memberTypes = readDeclaredMemberTypeNames(c);
    if (memberTypes != null) {
      if (memberTypes.misnamed().contains(identifier)) {
        // A member type with that simple name has a different binary name, or a member type with
        // that binary name has a different simple name.  Neither the binary name nor the absence
        // of the member type is known.
        throw new IncompatibleClassChangeError(
            "A member type of " + c.getName() + " named " + identifier + " is inconsistent");
      }
      return memberTypes.accessFlags().containsKey(identifier);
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
   * The member types that a class declares, according to the InnerClasses attribute of its class
   * file (JVMS 4.7.6).
   *
   * @param accessFlags the simple name of each member type that the class declares, mapped to its
   *     {@code inner_class_access_flags}
   * @param misnamed the simple names of member types whose entries disagree with their binary
   *     names: each name {@code N} such that an entry for a member type of the class either gives
   *     {@code N} as the simple name of a member type whose binary name is not that of the class,
   *     {@code $}, and {@code N}, or gives that binary name to a member type whose simple name is
   *     not {@code N}. The binary name of a member type is that of its declaring class, {@code $},
   *     and its simple name (JLS 13.1), so a class file that was edited or rewritten might have
   *     such an entry. Which member type, if any, such a name denotes cannot be determined.
   */
  private record DeclaredMemberTypes(Map<String, Integer> accessFlags, Set<String> misnamed) {}

  /**
   * What the class file of each class on the classpath shows about the class, as {@link
   * #readClassFileInfo(Class)} returns it, or an empty Optional if the class's class file cannot be
   * read or its {@code this_class} item is not the class.
   */
  private static final ClassValue<Optional<ClassFileInfo>> classFileInfos =
      new ClassValue<Optional<ClassFileInfo>>() {
        @Override
        protected Optional<ClassFileInfo> computeValue(Class<?> c) {
          try (InputStream stream = openDefiningClassFile(c)) {
            ClassFileInfo info = stream == null ? null : readClassFileInfo(stream);
            return info != null && info.binaryName().equals(c.getName())
                ? Optional.of(info)
                : Optional.empty();
          } catch (IOException | RuntimeException e) {
            return Optional.empty();
          }
        }
      };

  /**
   * Returns the simple names of the member types that a class declares, mapped to their access
   * flags, according to the InnerClasses attribute of its class file (JVMS 4.7.6), and the simple
   * names of member types whose entries disagree with their binary names. Unlike {@link
   * Class#getDeclaredClasses}, this method does not load the member types, so it succeeds even if
   * the class file of a member type is missing, malformed, or depends on a class that is not on the
   * classpath.
   *
   * @param c a class on the classpath
   * @return the member types that {@code c} declares, or null if the class file of {@code c} cannot
   *     be read
   */
  private static @Nullable DeclaredMemberTypes readDeclaredMemberTypeNames(Class<?> c) {
    ClassFileInfo info = readClassFileInfo(c);
    return info == null ? null : info.memberTypes();
  }

  /**
   * Returns true if the class file with the given binary name might be that of a member type named
   * {@code simpleName} of the type whose binary name is {@code ownerBinaryName}. The class file's
   * InnerClasses attribute describes how the class is nested, if at all (JVMS 4.7.6), even if the
   * class cannot be loaded. This method returns false if that metadata identifies another type,
   * such as a top-level class whose name contains {@code $}, and true if the class file cannot be
   * found or read.
   *
   * @param binaryName the binary name of a class, such as {@code q$Outer}
   * @param ownerBinaryName the binary name of the type of which the class might be a member type,
   *     such as {@code q}
   * @param simpleName the simple name that the class has if it is that member type, such as {@code
   *     Outer}
   * @return false if the class file of {@code binaryName} is known not to be that of the member
   *     type, and true otherwise
   */
  private static boolean isPossibleMemberClassFile(
      @BinaryName String binaryName, String ownerBinaryName, String simpleName) {
    String resourceName = binaryName.replace('.', '/') + ".class";
    ClassLoader classLoader = ToIndexFileConverter.class.getClassLoader();
    ClassLoader loader = classLoader != null ? classLoader : ClassLoader.getSystemClassLoader();
    ClassFileInfo info;
    try (InputStream stream = loader.getResourceAsStream(resourceName)) {
      info = stream == null ? null : readClassFileInfo(stream);
    } catch (IOException | RuntimeException e) {
      info = null;
    }
    if (info == null) {
      // How the class is nested cannot be determined.
      return true;
    }
    // The class file might be that of another class.  The class has no outer class if it is a
    // top-level, local, or anonymous class.
    return info.binaryName().equals(binaryName)
        && ownerBinaryName.equals(info.outerBinaryName())
        && simpleName.equals(info.simpleName());
  }

  /**
   * What the class file of a class shows about the class: its name and access flags, the member
   * types that it declares, and whether it is itself nested, according to its InnerClasses
   * attribute (JVMS 4.7.6). Unlike reflection, reading these does not load the class nor the class
   * that declares it.
   *
   * @param binaryName the binary name of the class, according to its {@code this_class} item
   * @param accessFlags the {@code access_flags} item of the class file
   * @param memberTypes the member types that the class declares
   * @param nested true if the InnerClasses attribute has an entry for the class itself, so that the
   *     class is a member type or a local or anonymous class rather than a top-level class
   * @param outerBinaryName the binary name of the class that declares the class, if the class is a
   *     member type, and otherwise null
   * @param simpleName the simple name of the class, if it is nested and not anonymous, and
   *     otherwise null
   */
  private record ClassFileInfo(
      String binaryName,
      int accessFlags,
      DeclaredMemberTypes memberTypes,
      boolean nested,
      @Nullable String outerBinaryName,
      @Nullable String simpleName) {}

  /**
   * Returns what the class file of a class shows about the class, as {@link ClassFileInfo}
   * describes, for a class that need not be loadable. The class file is the one that the class
   * loader that {@link #loadClass} uses finds.
   *
   * @param binaryName the binary name of a class
   * @return what the class file of the class shows, or null if it cannot be found or read, or if
   *     its {@code this_class} item is not {@code binaryName}
   */
  private static @Nullable ClassFileInfo readClassFileInfo(@BinaryName String binaryName) {
    String resourceName = binaryName.replace('.', '/') + ".class";
    ClassLoader classLoader = ToIndexFileConverter.class.getClassLoader();
    ClassLoader loader = classLoader != null ? classLoader : ClassLoader.getSystemClassLoader();
    try (InputStream stream = loader.getResourceAsStream(resourceName)) {
      ClassFileInfo info = stream == null ? null : readClassFileInfo(stream);
      return info != null && info.binaryName().equals(binaryName) ? info : null;
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }

  /**
   * Returns what the class file of a loaded class shows about the class, as {@link ClassFileInfo}
   * describes. The class file is the one in the classpath entry that defined the class, as for
   * {@link #openDefiningClassFile}.
   *
   * @param c a class on the classpath
   * @return what the class file of {@code c} shows, or null if it cannot be read
   */
  private static @Nullable ClassFileInfo readClassFileInfo(Class<?> c) {
    return classFileInfos.get(c).orElse(null);
  }

  /**
   * Returns what a class file shows about its class, as {@link ClassFileInfo} describes.
   *
   * @param stream the class file, which this method does not close
   * @return what the class file shows, or null if it cannot be read
   */
  private static @Nullable ClassFileInfo readClassFileInfo(InputStream stream) {
    try {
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
      int accessFlags = in.readUnsignedShort();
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
      Map<String, Integer> memberTypeFlags = new HashMap<>();
      Set<String> misnamed = new HashSet<>();
      String memberPrefix = thisClassName + "$";
      boolean nested = false;
      String outerClassName = null;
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
          String innerClassName = utf8Entries[classNameIndexes[in.readUnsignedShort()]];
          // An index of 0 yields null, because entry 0 of the constant pool is unused.  The entries
          // of a local or anonymous class have no outer class, and those of an anonymous class have
          // no simple name.
          int outerClassInfoIndex = in.readUnsignedShort();
          String entryOuterClassName = utf8Entries[classNameIndexes[outerClassInfoIndex]];
          int innerNameIndex = in.readUnsignedShort();
          String innerName = utf8Entries[innerNameIndex];
          int innerClassAccessFlags = in.readUnsignedShort();
          if (innerClassName == null
              || (entryOuterClassName == null && outerClassInfoIndex != 0)
              || (innerName == null && innerNameIndex != 0)) {
            // An index refers to a constant pool entry of the wrong kind, so the class file is
            // malformed.  Ignoring the entry could make a member type appear to be absent.
            return null;
          }
          // An entry describes a member type of `c` if its outer class is `c` (JVMS 4.7.6).
          if (thisClassName.equals(innerClassName)) {
            // The entry describes `c` itself, which is therefore nested.
            nested = true;
            outerClassName = entryOuterClassName;
            simpleName = innerName;
          } else if (thisClassName.equals(entryOuterClassName) && innerName != null) {
            memberTypeFlags.put(innerName, innerClassAccessFlags);
            if (!innerClassName.equals(memberPrefix + innerName)) {
              // The entry disagrees with the binary name of the member type (JLS 13.1), such as by
              // giving `O` as the simple name of `B$N`.  Neither `O` nor `N` is known to denote the
              // member type, nor to denote no member type.
              misnamed.add(innerName);
              if (innerClassName.startsWith(memberPrefix)) {
                misnamed.add(innerClassName.substring(memberPrefix.length()));
              }
            }
          }
        }
      }
      // A class file names classes in their internal form, with `/` separators (JVMS 4.2.1).
      return new ClassFileInfo(
          thisClassName.replace('/', '.'),
          accessFlags,
          new DeclaredMemberTypes(memberTypeFlags, misnamed),
          nested,
          outerClassName == null ? null : outerClassName.replace('/', '.'),
          simpleName);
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
      // in a JAR file, as `jar:file:/lib.jar!/p/C.class` for the location `file:/lib.jar`.  In a
      // multi-release JAR file, the class loader selects the entry for the running JVM, such as
      // `jar:file:/lib.jar!/META-INF/versions/9/p/C.class`, which is the class file of `c` too.
      String jarPrefix = "jar:" + locationString + "!/";
      boolean fromLocation;
      if (resourceString.startsWith(jarPrefix)) {
        String entry = decodeUrlPath(resourceString.substring(jarPrefix.length()));
        fromLocation = isClassFileEntry(entry, path);
      } else {
        fromLocation =
            resourceString.startsWith(directory)
                && decodeUrlPath(resourceString.substring(directory.length())).equals(path);
      }
      if (!fromLocation) {
        return null;
      }
    }
    return resource.openStream();
  }

  /**
   * Decodes the percent-encoded characters in part of the path of a URL. A class loader encodes
   * some characters of a resource name, such as non-ASCII letters, in the URL of the resource.
   *
   * @param urlPath part of the path of a URL, such as {@code p/Caf%c3%a9.class}
   * @return {@code urlPath}, without percent-encoding
   * @throws IllegalArgumentException if {@code urlPath} contains a malformed percent-encoding
   */
  private static String decodeUrlPath(String urlPath) {
    // `URLDecoder` decodes an HTML form, in which `+` represents a space.  In the path of a URL,
    // `+`
    // represents itself.
    return URLDecoder.decode(urlPath.replace("+", "%2B"), StandardCharsets.UTF_8);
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
    return isInheritedMemberType(c, nestedType.getModifiers(), packagePrivateInherited);
  }

  /**
   * Returns true if a member type of a class on the classpath, with the given access modifiers, is
   * inherited along an inheritance path, as for {@link #isInheritedMemberType(Class, Class,
   * boolean)}.
   *
   * @param c a class on the classpath, or null if it cannot be linked; then {@code modifiers} must
   *     come from a class file, in which a member type of an interface is explicitly public
   * @param modifiers the access modifiers or access flags of a member type that {@code c} declares;
   *     the access flags of the JVM and the modifiers of {@link java.lang.reflect.Modifier} agree
   *     for {@code public}, {@code private}, and {@code protected}
   * @param packagePrivateInherited whether a package-private member type of {@code c} is inherited
   *     along the inheritance path
   * @return true if the member type is inherited along the inheritance path
   */
  private static boolean isInheritedMemberType(
      @Nullable Class<?> c, int modifiers, boolean packagePrivateInherited) {
    if (c != null && c.isInterface()) {
      // A member type of an interface is implicitly public.
      return true;
    }
    if (java.lang.reflect.Modifier.isPrivate(modifiers)) {
      return false;
    }
    return packagePrivateInherited
        || java.lang.reflect.Modifier.isPublic(modifiers)
        || java.lang.reflect.Modifier.isProtected(modifiers);
  }

  /**
   * Returns true if a member type of a class on the classpath is accessible in the given package
   * (JLS 6.6.1). A protected member type is treated as accessible, because a name in a stub file is
   * often written in a subclass of the class that declares the member type; but see {@link
   * #isProtectedInOtherPackage}.
   *
   * @param c a class on the classpath
   * @param nestedType a member type that {@code c} declares
   * @param usePackage the package in which the name of {@code nestedType} is written; the unnamed
   *     package is {@code ""}
   * @return true if {@code nestedType} is accessible in {@code usePackage}
   */
  private static boolean isMemberTypeAccessible(
      Class<?> c, Class<?> nestedType, String usePackage) {
    return isMemberTypeAccessible(c, nestedType.getModifiers(), usePackage);
  }

  /**
   * Returns true if a member type of a class on the classpath, with the given access modifiers, is
   * accessible in the given package, as for {@link #isMemberTypeAccessible(Class, Class, String)}.
   *
   * @param c a class on the classpath
   * @param modifiers the access modifiers or access flags of a member type that {@code c} declares;
   *     the access flags of the JVM and the modifiers of {@link java.lang.reflect.Modifier} agree
   *     for {@code public}, {@code private}, and {@code protected}
   * @param usePackage the package in which the name of the member type is written; the unnamed
   *     package is {@code ""}
   * @return true if the member type is accessible in {@code usePackage}
   */
  private static boolean isMemberTypeAccessible(Class<?> c, int modifiers, String usePackage) {
    // A member type of an interface is implicitly public.
    return c.isInterface() || isMemberTypeAccessible(modifiers, c.getPackageName(), usePackage);
  }

  /**
   * Returns true if a member type with the given access modifiers is accessible in {@code
   * usePackage}, as for {@link #isMemberTypeAccessible(Class, Class, String)}.
   *
   * @param modifiers the access modifiers or access flags of a member type, which include {@code
   *     public} for a member type of an interface; the access flags of the JVM and the modifiers of
   *     {@link java.lang.reflect.Modifier} agree for {@code public}, {@code private}, and {@code
   *     protected}
   * @param declaringPackage the package of the class that declares the member type; the unnamed
   *     package is {@code ""}
   * @param usePackage the package in which the name of the member type is written; the unnamed
   *     package is {@code ""}
   * @return true if the member type is accessible in {@code usePackage}
   */
  private static boolean isMemberTypeAccessible(
      int modifiers, String declaringPackage, String usePackage) {
    if (java.lang.reflect.Modifier.isPublic(modifiers)
        || java.lang.reflect.Modifier.isProtected(modifiers)) {
      return true;
    }
    return !java.lang.reflect.Modifier.isPrivate(modifiers) && declaringPackage.equals(usePackage);
  }

  /**
   * Returns true if a member type that the stub file declares is accessible in the given package
   * (JLS 6.6.1), as {@link #isMemberTypeAccessible} determines for a member type on the classpath.
   *
   * <p>A stub file can omit the access modifier of a member type. For such a member type, this
   * method uses the access modifier that the classpath shows for it, as {@link
   * #classpathMemberAccess} determines, if any, and otherwise treats the member type as public.
   *
   * @param declaringType a type declaration of the stub file
   * @param member a member type that {@code declaringType} declares
   * @param usePackage the package in which the name of {@code member} is written; the unnamed
   *     package is {@code ""}
   * @return true if {@code member} is accessible in {@code usePackage}
   */
  private boolean isStubMemberTypeAccessible(
      TypeDeclaration<?> declaringType, TypeDeclaration<?> member, String usePackage) {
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
    ClasspathMemberAccess access = classpathMemberAccess(declaringType, member);
    return access == null
        || isMemberTypeAccessible(access.flags(), access.declaringPackage(), usePackage);
  }

  /**
   * The access modifiers of a member type, according to the classpath; the result of {@link
   * #classpathMemberAccess}.
   *
   * @param declaringPackage the package of the class on the classpath that declares the member
   *     type; the unnamed package is {@code ""}
   * @param flags the access modifiers or {@code inner_class_access_flags} of the member type. If an
   *     interface declares the member type, they include {@code public} and {@code static}.
   */
  private record ClasspathMemberAccess(String declaringPackage, int flags) {

    /**
     * Creates a ClasspathMemberAccess for a member type of a loaded class.
     *
     * @param declaringClass the class on the classpath that declares the member type
     * @param flags the access modifiers or {@code inner_class_access_flags} of the member type
     */
    ClasspathMemberAccess(Class<?> declaringClass, int flags) {
      this(
          declaringClass.getPackageName(),
          // A member type of an interface is implicitly public and static.
          declaringClass.isInterface()
              ? flags | java.lang.reflect.Modifier.PUBLIC | java.lang.reflect.Modifier.STATIC
              : flags);
    }
  }

  /**
   * Returns the access modifiers that the classpath shows for a member type that the stub file
   * declares, for use when the stub file omits its access modifier. They are those of the classpath
   * counterpart of the member type, if it can be loaded, and otherwise those that the class file of
   * the classpath counterpart of the declaring type lists for a member type of that simple name,
   * even if that counterpart cannot be linked.
   *
   * @param declaringType a type declaration of the stub file
   * @param member a member type that {@code declaringType} declares
   * @return the access modifiers of {@code member} according to the classpath, or null if they
   *     cannot be determined
   */
  private @Nullable ClasspathMemberAccess classpathMemberAccess(
      TypeDeclaration<?> declaringType, TypeDeclaration<?> member) {
    // `classpathClass` returns only a member type of the classpath counterpart of `declaringType`,
    // not an unrelated class with the same binary name.
    Class<?> classpathMember = classpathClass(member);
    if (classpathMember != null) {
      Class<?> classpathDeclaringType = classpathMember.getDeclaringClass();
      return classpathDeclaringType == null
          ? null
          : new ClasspathMemberAccess(classpathDeclaringType, classpathMember.getModifiers());
    }
    // The member type cannot be loaded, but the class file of the class that declares it lists its
    // access flags; or the classpath counterpart of `declaringType` does not declare it.
    Class<?> classpathDeclaringType = classpathClass(declaringType);
    if (classpathDeclaringType == null) {
      return unlinkableClasspathClasses.contains(declaringType)
          ? classFileMemberAccess(declaringType, member)
          : null;
    }
    DeclaredMemberTypes memberTypes = readDeclaredMemberTypeNames(classpathDeclaringType);
    Integer flags =
        memberTypes == null ? null : memberTypes.accessFlags().get(member.getNameAsString());
    return flags == null ? null : new ClasspathMemberAccess(classpathDeclaringType, flags);
  }

  /**
   * Returns the access modifiers that class files show for a member type that the stub file
   * declares, as for {@link #classpathMemberAccess}, without loading any class.
   *
   * @param declaringType a type declaration of the stub file that is in {@link
   *     #unlinkableClasspathClasses}
   * @param member a member type that {@code declaringType} declares
   * @return the access modifiers of {@code member} according to class files, or null if a class
   *     file is missing or cannot be read, or if the class files do not show that a class is nested
   *     as {@code member} is
   */
  private @Nullable ClasspathMemberAccess classFileMemberAccess(
      TypeDeclaration<?> declaringType, TypeDeclaration<?> member) {
    DeclaredMemberTypes memberTypes =
        classFileMemberTypeNames(qualifiedStubBinaryName(declaringType));
    Integer flags =
        memberTypes == null ? null : memberTypes.accessFlags().get(member.getNameAsString());
    if (flags == null) {
      return null;
    }
    // An unrelated class, such as a top-level class whose name contains `$`, can have the binary
    // name of `declaringType`, even if the class file of the enclosing type lists a member type
    // with
    // that binary name:  the two class files might come from different compilations.  So, check
    // both
    // the list of the enclosing type and what each nested class's own class file shows.
    TypeDeclaration<?> decl = declaringType;
    TypeDeclaration<?> enclosing = enclosingTypeDeclaration(decl);
    while (enclosing != null) {
      @SuppressWarnings("signature") // https://tinyurl.com/cfissue/658 for getNameAsString
      @Identifier String simpleName = decl.getNameAsString();
      DeclaredMemberTypes enclosingMemberTypes =
          classFileMemberTypeNames(qualifiedStubBinaryName(enclosing));
      if (enclosingMemberTypes == null
          || !enclosingMemberTypes.accessFlags().containsKey(simpleName)) {
        return null;
      }
      @BinaryName String binaryName = qualifiedStubBinaryName(decl);
      if (!isMemberTypeClassFile(readClassFileInfo(binaryName), binaryName, simpleName)) {
        return null;
      }
      decl = enclosing;
      enclosing = enclosingTypeDeclaration(decl);
    }
    ClassFileInfo outermost = readClassFileInfo(qualifiedStubBinaryName(decl));
    return outermost == null || outermost.nested()
        ? null
        : new ClasspathMemberAccess(stubPackage(declaringType), flags);
  }

  /**
   * Returns true if the given member type, found by a search for an inherited member type, is a
   * candidate only if the search finds no other candidate, because it is {@linkplain
   * #isProtectedInOtherPackage protected in a package other than} {@code usePackage}.
   *
   * @param memberType the result of a search for an inherited member type
   * @param usePackage the package in which the name of {@code memberType} is written, or null not
   *     to check whether it is accessible there; the unnamed package is {@code ""}
   * @return true if {@code usePackage} is non-null and {@code memberType} is a protected member
   *     type of a class in a package other than {@code usePackage}, or is {@link
   *     UndeterminedMemberType#PROTECTED_FALLBACK}
   */
  private boolean isProtectedFallback(Object memberType, @Nullable String usePackage) {
    return memberType == UndeterminedMemberType.PROTECTED_FALLBACK
        || (usePackage != null && isProtectedInOtherPackage(memberType, usePackage));
  }

  /**
   * Returns true if the given member type is a protected member type of a class in a package other
   * than {@code usePackage}. Such a member type is accessible only in a subclass of that class (JLS
   * 6.6.2.1), but the converter does not track the class in which a name is written. So {@link
   * #classMemberType} and {@link #inheritedMemberType} treat it as a candidate only if there is no
   * other candidate. Code that names such a member type and has another candidate is either outside
   * such a subclass, where the other candidate is the one named, or inside one, where the name is
   * ambiguous.
   *
   * @param memberType a member type: a {@link TypeDeclaration} of the stub file or a {@link Class}
   *     on the classpath
   * @param usePackage the package in which the name of {@code memberType} is written; the unnamed
   *     package is {@code ""}
   * @return true if {@code memberType} is a protected member type of a class, not an interface, in
   *     a package other than {@code usePackage}
   */
  private boolean isProtectedInOtherPackage(Object memberType, String usePackage) {
    if (memberType instanceof TypeDeclaration<?> member) {
      if (!(member.getParentNode().orElse(null) instanceof TypeDeclaration<?> declaringType)
          || (declaringType instanceof ClassOrInterfaceDeclaration classDecl
              && classDecl.isInterface())
          || declaringType instanceof AnnotationDeclaration
          || member.isPublic()
          || member.isPrivate()) {
        return false;
      }
      if (member.isProtected()) {
        return !stubPackage(declaringType).equals(usePackage);
      }
      // The stub file omits the access modifier, so use that of the classpath counterpart.
      ClasspathMemberAccess access = classpathMemberAccess(declaringType, member);
      return access != null
          && java.lang.reflect.Modifier.isProtected(access.flags())
          && !access.declaringPackage().equals(usePackage);
    } else if (memberType instanceof Class<?> clazz) {
      Class<?> declaringClass;
      try {
        declaringClass = clazz.getDeclaringClass();
      } catch (LinkageError | SecurityException e) {
        return false;
      }
      return declaringClass != null
          && !declaringClass.isInterface()
          && java.lang.reflect.Modifier.isProtected(clazz.getModifiers())
          && !declaringClass.getPackageName().equals(usePackage);
    }
    return false;
  }

  /**
   * Returns the member type named {@code identifier} that the classpath class with the same binary
   * name as {@code declaration} declares, whether or not it is inherited. A stub file often omits
   * some members of a type.
   *
   * @param declaration a type declaration in the stub file
   * @param identifier the simple name of a member type
   * @return the member type named {@code identifier} that the classpath class declares (a {@link
   *     Class}), null if there is no such classpath class, it declares no such member type, or it
   *     cannot be linked and is not known to declare one (see {@link
   *     #unlinkableClassDeclaredMemberType}), or {@link UndeterminedMemberType#INSTANCE} if it
   *     cannot be determined, such as because the class file of the classpath class cannot be read
   * @throws UnloadableMemberTypeException if the classpath class apparently declares a member type
   *     named {@code identifier}, but it cannot be loaded
   */
  private @Nullable Object classpathDeclaredMemberType(
      TypeDeclaration<?> declaration, @Identifier String identifier)
      throws UnloadableMemberTypeException {
    Class<?> clazz = classpathClass(declaration);
    if (unlinkableClasspathClasses.contains(declaration)) {
      return unlinkableClassDeclaredMemberType(declaration, identifier);
    }
    if (clazz == null) {
      if (undeterminedClasspathClasses.contains(declaration)) {
        // A class file has the binary name of `declaration`, but the class cannot be read, such as
        // because its version is too new for this JVM, or the class that it names as its declaring
        // class cannot be confirmed to be the counterpart of the enclosing type of `declaration`.
        // It might be the classpath counterpart of `declaration` and declare a member type named
        // `identifier`, which would hide every type of the same name that a search would otherwise
        // find, such as a member type of a supertype of `declaration`.
        return UndeterminedMemberType.INSTANCE;
      }
      // There is no classpath counterpart of `declaration`, or the available evidence shows that a
      // class with its binary name is not its counterpart.
      return null;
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
   * Returns true if a class file with the binary name of {@code declaration} is known to be that of
   * an unrelated class, which is not declared as {@code declaration} is. There are two cases:
   *
   * <ul>
   *   <li>{@code declaration} is top-level, and the class file shows that its class is nested. For
   *       example, {@code declaration} is a top-level class {@code p.Outer$Inner}, and the class
   *       file is that of the member type {@code p.Outer.Inner}.
   *   <li>{@code declaration} is a member type, and the {@linkplain #classpathClass classpath
   *       counterpart} of its enclosing type is known not to declare a member type with its simple
   *       name. For example, {@code declaration} is a member type {@code p.Outer.Inner}, and the
   *       class file is that of a top-level class {@code p.Outer$Inner}. If the enclosing type has
   *       no usable counterpart, such as because it cannot be linked, then the class file must show
   *       that its class is top-level, and the class file of the enclosing type, if it can be read,
   *       must not list such a member type.
   * </ul>
   *
   * @param declaration a type declaration in the stub file
   * @return true if a class file with the binary name of {@code declaration} is known to be that of
   *     an unrelated class; false if not, or if the class files that would show it cannot be read
   */
  private boolean isKnownNotCounterpart(TypeDeclaration<?> declaration) {
    TypeDeclaration<?> enclosing = enclosingTypeDeclaration(declaration);
    if (enclosing == null) {
      @BinaryName String binaryName = qualifiedStubBinaryName(declaration);
      ClassFileInfo info = readClassFileInfo(binaryName);
      return info != null && info.nested();
    }
    @SuppressWarnings("signature") // https://tinyurl.com/cfissue/658 for getNameAsString
    @Identifier String simpleName = declaration.getNameAsString();
    Class<?> enclosingClass = classpathClass(enclosing);
    if (enclosingClass == null) {
      // The enclosing type has no usable counterpart, but class files can be read without loading
      // their classes.
      DeclaredMemberTypes enclosingMemberTypes =
          classFileMemberTypeNames(qualifiedStubBinaryName(enclosing));
      if (enclosingMemberTypes != null
          && (enclosingMemberTypes.accessFlags().containsKey(simpleName)
              || enclosingMemberTypes.misnamed().contains(simpleName))) {
        // The classpath might have a counterpart of `declaration`, whose members are unknown.
        return false;
      }
      @BinaryName String memberBinaryName = qualifiedStubBinaryName(declaration);
      ClassFileInfo memberInfo = readClassFileInfo(memberBinaryName);
      return memberInfo != null && !memberInfo.nested();
    }
    try {
      return !declaresMemberTypeNamed(enclosingClass, simpleName);
    } catch (LinkageError | SecurityException e) {
      // Whether the counterpart declares the member type cannot be determined.
      return false;
    }
  }

  /**
   * Returns the member type named {@code identifier} that the classpath counterpart of {@code
   * declaration}, which cannot be linked, declares according to its class file. Like every declared
   * member type, it shadows the types of the same name in enclosing scopes (JLS 6.4.1).
   *
   * @param declaration a type declaration in the stub file that is in {@link
   *     #unlinkableClasspathClasses}
   * @param identifier the simple name of a member type
   * @return the member type (a {@link Class}), or null if the class file does not list one or if
   *     the class files do not show that the class is declared as {@code declaration} is; or {@link
   *     UndeterminedMemberType#INSTANCE} if the class file lists a member type whose simple name
   *     disagrees with its binary name, so that which member type, if any, {@code identifier} names
   *     cannot be determined, or if a class file that would show whether the class declares the
   *     member type is missing or cannot be read, but {@link #mightBeMemberTypeByName} returns
   *     true. {@link Class#getDeclaringClass} might throw a LinkageError for the result.
   * @throws UnloadableMemberTypeException if the class file lists the member type, but the member
   *     type cannot be loaded
   */
  private @Nullable Object unlinkableClassDeclaredMemberType(
      TypeDeclaration<?> declaration, @Identifier String identifier)
      throws UnloadableMemberTypeException {
    @BinaryName String binaryName = qualifiedStubBinaryName(declaration);
    DeclaredMemberTypes memberTypes = classFileMemberTypeNames(binaryName);
    if (memberTypes == null) {
      return mightBeMemberTypeByName(declaration, identifier)
          ? UndeterminedMemberType.INSTANCE
          : null;
    }
    boolean isMisnamed = memberTypes.misnamed().contains(identifier);
    if (!isMisnamed && !memberTypes.accessFlags().containsKey(identifier)) {
      // The class file shows that the class declares no such member type.
      return null;
    }
    // An unrelated class, such as a top-level class whose name contains `$`, can have the binary
    // name of a member type of the stub file.  As in `classFileMemberAccess`, check both the list
    // of the enclosing type and what each nested class's own class file shows, because the two
    // class files might come from different compilations.
    TypeDeclaration<?> decl = declaration;
    TypeDeclaration<?> enclosing = enclosingTypeDeclaration(decl);
    while (enclosing != null) {
      @SuppressWarnings("signature") // https://tinyurl.com/cfissue/658 for getNameAsString
      @Identifier String simpleName = decl.getNameAsString();
      DeclaredMemberTypes enclosingMemberTypes =
          classFileMemberTypeNames(qualifiedStubBinaryName(enclosing));
      if (enclosingMemberTypes == null) {
        return mightBeMemberTypeByName(declaration, identifier)
            ? UndeterminedMemberType.INSTANCE
            : null;
      }
      if (!enclosingMemberTypes.accessFlags().containsKey(simpleName)) {
        // The class file of the enclosing type shows that the class is unrelated to `declaration`.
        return null;
      }
      @BinaryName String declBinaryName = qualifiedStubBinaryName(decl);
      if (!isMemberTypeClassFile(readClassFileInfo(declBinaryName), declBinaryName, simpleName)) {
        // The class's own class file shows that the class is unrelated to `declaration`.
        return null;
      }
      decl = enclosing;
      enclosing = enclosingTypeDeclaration(decl);
    }
    ClassFileInfo outermost = readClassFileInfo(qualifiedStubBinaryName(decl));
    if (outermost != null && outermost.nested()) {
      // `decl` is top-level, but the class with its binary name is not.
      return null;
    }
    if (isMisnamed) {
      // As in `declaresMemberTypeNamed`, neither the binary name nor the absence of the member type
      // is known.
      return UndeterminedMemberType.INSTANCE;
    }
    @SuppressWarnings("signature") // the binary name of a non-array class, `$`, and an identifier
    @ClassGetName String memberName = binaryName + "$" + identifier;
    Class<?> result;
    try {
      result = loadClass(memberName);
    } catch (ClassFormatError e) {
      result = null;
    }
    // The class named `memberName` might be unrelated to the member type, such as a top-level class
    // whose name contains `$`.  Then the member type itself cannot be loaded.
    if (result == null || !Boolean.TRUE.equals(isMemberTypeOf(result, binaryName, identifier))) {
      throw new UnloadableMemberTypeException(memberTypes.accessFlags().get(identifier));
    }
    return result;
  }

  /**
   * Returns the member types that a class on the classpath declares, according to its class file.
   * Unlike {@link #declaresMemberTypeNamed}, this method does not require that the class can be
   * loaded.
   *
   * @param binaryName a binary name
   * @return the member types that the class named {@code binaryName} declares, or null if the
   *     classpath has no such class file or it cannot be read
   */
  private @Nullable DeclaredMemberTypes classFileMemberTypeNames(@BinaryName String binaryName) {
    if (classFileMemberTypeNamesCache.containsKey(binaryName)) {
      return classFileMemberTypeNamesCache.get(binaryName);
    }
    ClassFileInfo info = readClassFileInfo(binaryName);
    DeclaredMemberTypes result = info == null ? null : info.memberTypes();
    classFileMemberTypeNamesCache.put(binaryName, result);
    return result;
  }

  /**
   * Returns true if the classpath has a class file with the binary name of a member type named
   * {@code identifier} of {@code declaration}, other than that of a top-level class whose name
   * contains {@code $}. The binary name of a member type is that of its declaring class, {@code $},
   * and its simple name (JLS 13.1). Therefore, if there is no such class file, this method assumes
   * that the classpath class with the binary name of {@code declaration} declares no such member
   * type, even if that class cannot be loaded. {@link #unlinkableClassDeclaredMemberType} uses this
   * method only if the class files that would list the member type cannot be read.
   *
   * @param declaration a type declaration in the stub file
   * @param identifier the simple name of a member type
   * @return true if the classpath class with the binary name of {@code declaration} might declare a
   *     member type named {@code identifier}
   */
  private boolean mightBeMemberTypeByName(
      TypeDeclaration<?> declaration, @Identifier String identifier) {
    @SuppressWarnings("signature") // a binary name, `$`, and an identifier
    @BinaryName String binaryName = qualifiedStubBinaryName(declaration) + "$" + identifier;
    try {
      Class<?> candidate = loadClassIfPresent(binaryName);
      return candidate != null
          && (candidate.getDeclaringClass() != null || candidate.getEnclosingClass() != null);
    } catch (LinkageError | SecurityException e) {
      // The class file exists, but it, or the class that declares it, cannot be loaded or read.
      return true;
    }
  }

  /**
   * Returns true if the stub file omits a member type named {@code identifier} of {@code
   * declaration}, and the classpath class with the binary name of {@code declaration} cannot be
   * linked but a class file has the binary name of the member type. That class file does not
   * determine what a simple name denotes, because the class might not declare the member type. A
   * name that is qualified by the name of {@code declaration}, however, most likely denotes the
   * class with that binary name.
   *
   * @param declaration a type declaration in the stub file, for which {@link #memberType} yields an
   *     undetermined result for {@code identifier}
   * @param identifier the simple name of a member type
   * @return true if only the binary name indicates that the classpath counterpart of {@code
   *     declaration} declares {@code identifier}
   */
  private boolean isMemberTypeOfUnlinkableClass(
      TypeDeclaration<?> declaration, @Identifier String identifier) {
    try {
      if (!(classpathDeclaredMemberType(declaration, identifier) instanceof UndeterminedMemberType)
          || !unlinkableClasspathClasses.contains(declaration)) {
        return false;
      }
      // If the class file lists a misnamed member type, then the binary name of the member type is
      // unknown.
      DeclaredMemberTypes memberTypes =
          classFileMemberTypeNames(qualifiedStubBinaryName(declaration));
      return memberTypes == null || !memberTypes.misnamed().contains(identifier);
    } catch (UnloadableMemberTypeException e) {
      // The class file of the classpath counterpart of `declaration` shows that it declares the
      // member type.
      return false;
    }
  }

  /**
   * Returns the member type named {@code identifier} that {@code declaration} inherits from its
   * supertypes, and that is inherited by the subtypes of {@code declaration} along an inheritance
   * path (as defined at {@link #classMemberType(Class, String, String, String, CompilationUnit)}).
   *
   * <p>Applying the constraint of the whole inheritance path while choosing among the supertypes,
   * rather than afterward, lets a member type that a subtype along the path does not inherit yield
   * to one, from a later supertype, that every subtype along the path inherits. Likewise, if {@code
   * usePackage} is non-null, then a member type that is not accessible in {@code usePackage} yields
   * to one from a later supertype that is, as for {@link #classMemberType(Class, String, String,
   * String, CompilationUnit)}.
   *
   * <p>If {@code staticOnly} is true, then a member type that is not static is not a candidate, as
   * for {@link #classMemberType(Class, String, String, String, CompilationUnit, boolean)}. Such a
   * member type hides the member types of the same name in the supertypes of the type that declares
   * it, but not those of another supertype.
   *
   * @param declaration a type declaration in the stub file
   * @param identifier the simple name of a member type
   * @param mixedPackages true if {@code declaration} and its subtypes along the inheritance path
   *     are not all in one package
   * @param usePackage the package in which the name of the member type is written, or null not to
   *     check whether an inherited member type is accessible there; the unnamed package is {@code
   *     ""}
   * @param staticOnly true to skip an inherited member type that is not static
   * @return the inherited member type: a {@link TypeDeclaration} if the stub file declares it, a
   *     {@link Class} if it is on the classpath, null if there is none, {@link
   *     SkippedUnlinkableSupertype#INSTANCE} if none was found but a supertype that cannot be
   *     linked might declare one, or {@link UndeterminedMemberType#INSTANCE} if it cannot be
   *     determined
   */
  private @Nullable Object inheritedMemberType(
      TypeDeclaration<?> declaration,
      @Identifier String identifier,
      boolean mixedPackages,
      @Nullable String usePackage,
      boolean staticOnly) {
    Map<InheritedMemberTypeKey, Cached<@Nullable Object>> cache =
        inheritedMemberTypesCache.computeIfAbsent(declaration, d -> new HashMap<>());
    InheritedMemberTypeKey key =
        new InheritedMemberTypeKey(identifier, mixedPackages, usePackage, staticOnly);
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
    boolean enclosingSkippedUnlinkable = skippedUnlinkable;
    skippedUnlinkable = false;
    boolean enclosingCycleCut = inheritanceCycleCut;
    inheritanceCycleCut = false;
    Set<Visited> enclosingVisited = inheritanceVisited;
    // The nodes of the nested computations and reused results.  The node of this computation
    // refers to them rather than copying the type declarations that they record.
    Set<Visited> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    inheritanceVisited = visited;
    Visited node = null;
    try {
      Object result =
          inheritedMemberTypeUncached(
              declaration, identifier, mixedPackages, usePackage, staticOnly);
      if (skippedUnlinkable) {
        // A supertype that the search passed might declare a member type named `identifier`.  If
        // there is no result, then tell the caller, which might search other supertypes.
        result =
            result == null ? SkippedUnlinkableSupertype.INSTANCE : UndeterminedMemberType.INSTANCE;
      }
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
      skippedUnlinkable = enclosingSkippedUnlinkable;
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
   * @param usePackage the package in which the name of the member type is written, as for {@link
   *     #inheritedMemberType}, or null
   * @param staticOnly true to skip an inherited member type that is not static
   * @return the inherited member type: a {@link TypeDeclaration} if the stub file declares it, a
   *     {@link Class} if it is on the classpath, null if there is none, or {@link
   *     UndeterminedMemberType#INSTANCE} if it cannot be determined
   */
  private @Nullable Object inheritedMemberTypeUncached(
      TypeDeclaration<?> declaration,
      @Identifier String identifier,
      boolean mixedPackages,
      @Nullable String usePackage,
      boolean staticOnly) {
    if (!inheritanceVisiting.add(declaration)) {
      inheritanceCycleCut = true;
      return null;
    }
    try {
      // The package of `declaration` and of every subtype along the inheritance path, as for the
      // `subclassPackage` argument of `classMemberType`.
      String pathPackage = mixedPackages ? MIXED_PACKAGES : stubPackage(declaration);
      // At each classpath class that a search of a classpath supertype reaches, the stub file's
      // declaration of the class, if any, takes precedence, as for a supertype that a stub
      // declaration names.  `classMemberType` seeks that declaration first in this compilation
      // unit.
      CompilationUnit declarationCu = declaration.findCompilationUnit().orElse(null);
      // The classpath classes that the supertypes that `declaration` names denote: each supertype
      // that is on the classpath, and the classpath counterpart of each supertype that the stub
      // file declares.  A classpath class that merely has the binary name of a stub declaration,
      // but is declared differently, such as a top-level class `p.Outer$Inner` for a member type
      // `p.Outer.Inner`, is not among them.  It is an identity set because a class is unique.
      Set<Class<?>> namedClasspathSupertypes = Collections.newSetFromMap(new IdentityHashMap<>());
      // The names, as written with their qualifiers, of the supertypes that `declaration` names but
      // that were not resolved.
      Set<String> unresolvedSupertypes = new HashSet<>();
      // The first inherited candidate that is a protected member type of a class in a package other
      // than `usePackage`, or null if there is none.  As in `classMemberType`, it is the result
      // only if there is no other candidate.
      Object protectedCandidate = null;
      for (ClassOrInterfaceType supertype : supertypes(declaration)) {
        // Resolving the supertype's name is not part of the search for `identifier`.
        boolean skippedBefore = skippedUnlinkable;
        Object superDecl = resolveSupertype(supertype);
        skippedUnlinkable = skippedBefore;
        if (superDecl instanceof UndeterminedMemberType) {
          // The supertype might declare or inherit a member type named `identifier`, so a member
          // type of a later supertype or of an outer scope might not be the one that it names.
          return superDecl;
        }
        if (superDecl instanceof TypeDeclaration<?> superTypeDecl) {
          Class<?> counterpart = classpathClass(superTypeDecl);
          if (counterpart != null) {
            namedClasspathSupertypes.add(counterpart);
          }
          Object nestedType =
              stubSupertypeMemberType(
                  superTypeDecl, identifier, pathPackage, usePackage, staticOnly);
          // An undetermined result also ends the search, because a member type of a later
          // supertype might not be the one that `identifier` names.
          if (nestedType != null) {
            if (!isProtectedFallback(nestedType, usePackage)) {
              return nestedType;
            }
            if (protectedCandidate == null) {
              protectedCandidate = nestedType;
            }
          }
        } else if (superDecl instanceof Class<?> superClass) {
          namedClasspathSupertypes.add(superClass);
          Object nestedType =
              classMemberType(
                  superClass, identifier, pathPackage, usePackage, declarationCu, staticOnly);
          if (nestedType != null) {
            if (!isProtectedFallback(nestedType, usePackage)) {
              return nestedType;
            }
            if (protectedCandidate == null) {
              protectedCandidate = nestedType;
            }
          }
        } else {
          unresolvedSupertypes.add(supertype.getNameWithScope());
        }
      }
      if (declaration instanceof EnumDeclaration) {
        // The implicit superclass of an enum declares the member type `Enum.EnumDesc`.
        Object nestedType =
            classMemberType(
                Enum.class, identifier, pathPackage, usePackage, declarationCu, staticOnly);
        if (nestedType != null) {
          if (!isProtectedFallback(nestedType, usePackage)) {
            return nestedType;
          }
          if (protectedCandidate == null) {
            protectedCandidate = nestedType;
          }
        }
        namedClasspathSupertypes.add(Enum.class);
      }
      // A stub file often omits some supertypes of a type that is on the classpath.  Search the
      // supertypes of the classpath type that the stub declaration does not name, after the ones
      // that it names, so that the stub file's declarations take precedence.  If a named supertype
      // could not be resolved, it might be a classpath supertype that its name could denote, so do
      // not search such a classpath supertype, nor one whose simple name cannot be read.
      Class<?> classpathType = classpathClass(declaration);
      if (classpathType != null) {
        try {
          List<Class<?>> classpathSupertypes = new ArrayList<>();
          // A class has only one superclass, so if the stub declaration names one, then it does not
          // omit the superclass, even if the one that it names differs from that of the classpath
          // class.
          boolean namesSuperclass =
              declaration instanceof ClassOrInterfaceDeclaration classDecl
                  && !classDecl.isInterface()
                  && !classDecl.getExtendedTypes().isEmpty();
          if (!namesSuperclass && classpathType.getSuperclass() != null) {
            classpathSupertypes.add(classpathType.getSuperclass());
          }
          classpathSupertypes.addAll(Arrays.asList(classpathType.getInterfaces()));
          for (Class<?> classpathSupertype : classpathSupertypes) {
            if (namedClasspathSupertypes.contains(classpathSupertype)
                || (!unresolvedSupertypes.isEmpty()
                    && mayDenote(classpathSupertype, unresolvedSupertypes))) {
              continue;
            }
            // `classMemberType` uses the stub file's declaration of the supertype, if any, as for a
            // supertype that the stub declaration names.
            Object nestedType =
                classMemberType(
                    classpathSupertype,
                    identifier,
                    pathPackage,
                    usePackage,
                    declarationCu,
                    staticOnly);
            if (nestedType != null) {
              if (!isProtectedFallback(nestedType, usePackage)) {
                return nestedType;
              }
              if (protectedCandidate == null) {
                protectedCandidate = nestedType;
              }
            }
          }
        } catch (NoClassDefFoundError | SecurityException e) {
          // A class that `classpathType` depends on is not on the classpath; skip its supertypes.
        }
      }
      return protectedCandidate;
    } finally {
      inheritanceVisiting.remove(declaration);
    }
  }

  /**
   * Returns true if one of the given type names, which could not be resolved, might denote a class
   * on the classpath. A name might denote the class if its last identifier is the class's simple
   * name and, if the name is qualified, either the class is not top-level or the qualifier is the
   * class's package. A qualified name denotes a top-level class only via its package, but it can
   * denote a member type via a type that declares or inherits it, such as {@code Sub.N} for a
   * member type {@code N} that {@code Sub} inherits from {@code Base}. This method also returns
   * true if the simple name of {@code clazz}, or whether it is top-level, cannot be read.
   *
   * @param clazz a class on the classpath
   * @param names type names, such as {@code Map} or {@code missing.Map}, that could not be resolved
   * @return true if a name in {@code names} might denote {@code clazz}, or if that cannot be
   *     determined
   */
  private static boolean mayDenote(Class<?> clazz, Set<String> names) {
    String simpleName;
    boolean topLevel;
    try {
      simpleName = clazz.getSimpleName();
      topLevel = clazz.getEnclosingClass() == null;
    } catch (LinkageError | SecurityException e) {
      // The class that declares `clazz` cannot be loaded or read, such as because its class file
      // is missing or malformed, or the class files of `clazz` and of that class disagree about
      // whether `clazz` is a member type.
      return true;
    }
    for (String name : names) {
      int lastDot = name.lastIndexOf('.');
      if (!name.substring(lastDot + 1).equals(simpleName)) {
        continue;
      }
      if (lastDot < 0 || !topLevel || name.substring(0, lastDot).equals(clazz.getPackageName())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Searches the stub file's declaration of a class on the classpath, if any, for a member type
   * that it declares or inherits, and that is inherited along an inheritance path, as {@link
   * #stubSupertypeMemberType} does. A stub declaration that has the binary name of {@code c} but is
   * declared differently, such as a member type {@code p.Outer.Base} for a top-level class {@code
   * p.Outer$Base}, is unrelated to {@code c}, so this method ignores it and seeks another stub
   * declaration with that binary name.
   *
   * @param cu the compilation unit of the stub file in which to seek the stub declaration first, as
   *     for {@link #stubDeclarationOfBinaryName(CompilationUnit, String)}, or null
   * @param c a class on the classpath, reached by a search for an inherited member type
   * @param identifier the simple name of a member type
   * @param pathPackage the package of every subclass of {@code c} along the inheritance path, or
   *     {@link #MIXED_PACKAGES} if they are not all in one package
   * @param usePackage the package in which the name of the member type is written, or null not to
   *     check whether the member type is accessible there, as for {@link #stubSupertypeMemberType}
   * @param staticOnly true to skip a member type that is not static, as for {@link
   *     #stubSupertypeMemberType}
   * @return {@link NoStubCounterpart#INSTANCE} if the stub file does not declare {@code c}, and
   *     otherwise the result of {@link #stubSupertypeMemberType} for the stub declaration of {@code
   *     c}
   */
  private @Nullable Object stubCounterpartMemberType(
      @Nullable CompilationUnit cu,
      Class<?> c,
      @Identifier String identifier,
      String pathPackage,
      @Nullable String usePackage,
      boolean staticOnly) {
    TypeDeclaration<?> stubDecl = stubDeclarationOfClass(cu, c);
    if (stubDecl == null) {
      return NoStubCounterpart.INSTANCE;
    }
    return stubSupertypeMemberType(stubDecl, identifier, pathPackage, usePackage, staticOnly);
  }

  /**
   * Returns the member type named {@code identifier} that {@code superTypeDecl} declares or
   * inherits, and that is inherited by the subtypes of {@code superTypeDecl} along an inheritance
   * path (as defined at {@link #classMemberType(Class, String, String, String, CompilationUnit)}).
   * {@code superTypeDecl} is a direct supertype of a type along the path: one that the type's stub
   * declaration names, or one that the classpath class with the type's binary name has.
   *
   * <p>A member type that the supertype declares, in the stub file or on the classpath, hides every
   * member type of the same name in the supertype's own supertypes (JLS 8.5), even if it is not
   * inherited along the path because it is inaccessible. A member type that is not inherited does
   * not hide a member type of another supertype of the subtype, though. Likewise, if {@code
   * usePackage} is non-null, then a member type that the supertype declares but that is not
   * accessible in {@code usePackage} is not the result, but it hides the member types of the same
   * name in the supertype's own supertypes. So does a member type that is not static, if {@code
   * staticOnly} is true.
   *
   * @param superTypeDecl a supertype, declared in the stub file, of a type along the path
   * @param identifier the simple name of a member type
   * @param pathPackage the package of every subtype of {@code superTypeDecl} along the inheritance
   *     path, or {@link #MIXED_PACKAGES} if they are not all in one package
   * @param usePackage the package in which the name of the member type is written, or null not to
   *     check whether the member type is accessible there; the unnamed package is {@code ""}
   * @param staticOnly true to skip a member type that is not static, as for a static import, which
   *     imports only static members (JLS 7.5.3, 7.5.4)
   * @return the inherited member type: a {@link TypeDeclaration} if the stub file declares it, a
   *     {@link Class} if it is on the classpath, null if there is none, it is not inherited along
   *     the path, it is not accessible in {@code usePackage}, or {@code staticOnly} is true and it
   *     is not static; or {@link UndeterminedMemberType#INSTANCE} if it cannot be determined. If
   *     the result is null but a supertype that cannot be linked might declare the member type,
   *     then this method also sets {@link #skippedUnlinkable}.
   */
  private @Nullable Object stubSupertypeMemberType(
      TypeDeclaration<?> superTypeDecl,
      @Identifier String identifier,
      String pathPackage,
      @Nullable String usePackage,
      boolean staticOnly) {
    TypeDeclaration<?> nestedType = memberTypeDeclaration(superTypeDecl, identifier);
    if (nestedType != null) {
      if (!isInheritedStubMemberType(superTypeDecl, nestedType, pathPackage)) {
        return null;
      }
      if (usePackage != null
          && !isStubMemberTypeAccessible(superTypeDecl, nestedType, usePackage)) {
        return null;
      }
      if (staticOnly && !isStaticMemberType(nestedType)) {
        return null;
      }
      return nestedType;
    }
    // A stub file often omits some member types of a type that is on the classpath.
    Object classpathNestedType;
    try {
      classpathNestedType = classpathDeclaredMemberType(superTypeDecl, identifier);
    } catch (UnloadableMemberTypeException e) {
      if (staticOnly && isKnownNonStatic(classpathClass(superTypeDecl), e.accessFlags)) {
        return null;
      }
      // The member type hides the ones in the supertypes of `superTypeDecl`.  If the class file of
      // the classpath class shows that the member type, such as a private one, is not inherited
      // along the path, or that it is not accessible in `usePackage`, then a member type of another
      // supertype can be the result instead, as for a loadable member type below.
      // `classpathClass` returns null if the classpath class cannot be linked.
      Class<?> classpathDeclaringType = classpathClass(superTypeDecl);
      Integer accessFlags = e.accessFlags;
      if (classpathDeclaringType == null && accessFlags != null) {
        return unlinkableClassInheritedMemberType(
            accessFlags, stubPackage(superTypeDecl), pathPackage, usePackage);
      }
      if (e.isKnownNotInherited(
              classpathDeclaringType, stubPackage(superTypeDecl).equals(pathPackage))
          || (classpathDeclaringType != null
              && usePackage != null
              && e.isKnownInaccessible(classpathDeclaringType, usePackage))) {
        return null;
      }
      if (classpathDeclaringType != null
          && usePackage != null
          && e.isKnownProtectedInOtherPackage(classpathDeclaringType, usePackage)) {
        // The caller continues the search for another candidate, as for a loadable protected
        // member type.
        return UndeterminedMemberType.PROTECTED_FALLBACK;
      }
      // Otherwise, whether it is inherited along the path and accessible in `usePackage` cannot be
      // determined, as in `classMemberType`.  If it is, then it is the member type that
      // `identifier` names, or the name is ambiguous; if it is not, then a member type of another
      // supertype can be the result instead.
      return UndeterminedMemberType.INSTANCE;
    }
    if (staticOnly
        && classpathNestedType instanceof Class<?> classpathMember
        && !isStaticMemberType(classpathMember)) {
      // The member type does not hide a member type of another supertype.
      return null;
    }
    if (classpathNestedType instanceof Class<?> unlinkableClassMember
        && unlinkableClasspathClasses.contains(superTypeDecl)) {
      // The class that declares the member type cannot be linked, so do not call
      // `getDeclaringClass`.
      return unlinkableClassInheritedMemberType(
          unlinkableClassMember.getModifiers(),
          unlinkableClassMember.getPackageName(),
          pathPackage,
          usePackage);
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
      if (!isInheritedMemberType(
          classpathDeclaringType,
          classpathNestedClass,
          classpathDeclaringType.getPackageName().equals(pathPackage))) {
        return null;
      }
      if (usePackage != null
          && !isMemberTypeAccessible(classpathDeclaringType, classpathNestedClass, usePackage)) {
        return null;
      }
      return classpathNestedClass;
    }
    if (classpathNestedType == null) {
      // A member annotation interface that the input JAIF file defines as a member of
      // `superTypeDecl` hides the member types of the same name in its supertypes.  It is treated
      // as public, so it is inherited and accessible.
      JaifMemberType jaifMember =
          jaifMemberType(qualifiedStubBinaryName(superTypeDecl), identifier);
      if (jaifMember != null) {
        return jaifMember;
      }
    }
    Object inherited =
        inheritedMemberType(
            superTypeDecl,
            identifier,
            !stubPackage(superTypeDecl).equals(pathPackage),
            usePackage,
            staticOnly);
    if (inherited instanceof SkippedUnlinkableSupertype
        || (inherited == null && unlinkableClasspathClasses.contains(superTypeDecl))) {
      // `superTypeDecl`, or a supertype of it, might declare a member type named `identifier`.  If
      // the search finds one in a later supertype, then the member type is undetermined.
      skippedUnlinkable = true;
      return null;
    }
    return undeterminedIfUnlinkable(superTypeDecl, inherited);
  }

  /**
   * Returns the result of {@link #stubSupertypeMemberType} for a member type that a classpath class
   * that cannot be linked declares, according to class files.
   *
   * @param accessFlags the access flags of the member type, from a class file, in which a member
   *     type of an interface is explicitly public
   * @param declaringPackage the package of the class that declares the member type
   * @param pathPackage the package of every subtype of the declaring class along the inheritance
   *     path, or {@link #MIXED_PACKAGES} if they are not all in one package
   * @param usePackage the package in which the name of the member type is written, or null not to
   *     check whether the member type is accessible there; the unnamed package is {@code ""}
   * @return null if the member type is not inherited along the path or is not accessible in {@code
   *     usePackage}, so that it does not hide a member type of another supertype; {@link
   *     UndeterminedMemberType#PROTECTED_FALLBACK} if it is protected and {@code usePackage} is
   *     another package; and otherwise {@link UndeterminedMemberType#INSTANCE}
   */
  private static @Nullable UndeterminedMemberType unlinkableClassInheritedMemberType(
      int accessFlags, String declaringPackage, String pathPackage, @Nullable String usePackage) {
    if (java.lang.reflect.Modifier.isPublic(accessFlags)) {
      return UndeterminedMemberType.INSTANCE;
    }
    if (java.lang.reflect.Modifier.isPrivate(accessFlags)) {
      return null;
    }
    boolean usedInOtherPackage = usePackage != null && !declaringPackage.equals(usePackage);
    if (java.lang.reflect.Modifier.isProtected(accessFlags)) {
      return usedInOtherPackage
          ? UndeterminedMemberType.PROTECTED_FALLBACK
          : UndeterminedMemberType.INSTANCE;
    }
    // The member type is package-private.
    return declaringPackage.equals(pathPackage) && !usedInOtherPackage
        ? UndeterminedMemberType.INSTANCE
        : null;
  }

  /**
   * Returns true if {@code member}, which {@code declaringType} declares, is inherited along an
   * inheritance path. As for {@link #isInheritedMemberType}, a member type is inherited only if it
   * is not private and it is accessible in every subtype along the path (JLS 8.5): it is public or
   * protected, it is a member of an interface or annotation interface (and so implicitly public),
   * or every subtype along the path is in its package.
   *
   * <p>A stub file can omit the access modifier of a member type. For such a member type, this
   * method uses the access modifier that the classpath shows for it, as {@link
   * #classpathMemberAccess} determines, if any, and otherwise treats the member type as public.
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
    ClasspathMemberAccess access = classpathMemberAccess(declaringType, member);
    return access == null
        || isInheritedMemberType(
            null, access.flags(), access.declaringPackage().equals(pathPackage));
  }

  /**
   * Returns the package of the given type declaration of the stub file.
   *
   * <p>A declaration that is not part of any compilation unit is in the package that the
   * {@linkplain #ToIndexFileConverter(PackageDeclaration, List, AScene, Map) public constructor}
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
   *     if the name denotes a member type that exists but cannot be loaded, or null if it is not
   *     found or is a top-level class that cannot be loaded, such as because its superclass is not
   *     on the classpath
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
    MemberName resolved;
    try {
      resolved = classBinaryNameOrThrow(supertype, declaration, typeName, identifiers);
    } catch (UndeterminedNameException | ClassFormatError e) {
      // A ClassFormatError means that a class that the name might denote exists but cannot be read.
      return UndeterminedMemberType.INSTANCE;
    }
    if (resolved == null) {
      return null;
    }
    if (resolved.unloadable()) {
      // The name denotes a member type that cannot be loaded, as for an UnloadableMemberType above,
      // but via an import or a type that the stub file declares.  It might declare or inherit any
      // member type, so it is not an absent supertype, which a search could skip.  A type with its
      // binary name that can be loaded is unrelated, such as a top-level class whose name contains
      // `$`, so it must not serve as the supertype.  Test this before loading the class, which
      // throws if its class file cannot be read.
      return UndeterminedMemberType.INSTANCE;
    }
    String binaryName = resolved.binaryName();
    TypeDeclaration<?> stubDecl = stubDeclarationOfBinaryName(supertype, binaryName);
    // A stub declaration of the class that the name denotes takes precedence over the class.  A
    // stub declaration that merely has the class's binary name, such as a top-level class
    // `p.Base$Deep` when the name denotes the member type `Deep` of the classpath class `p.Base`,
    // does not.  A name that denotes a type ends with the type's simple name.
    if (stubDecl != null
        && stubDecl.getNameAsString().equals(identifiers[identifiers.length - 1])) {
      // If `declaration` is null, then the name, such as a fully qualified one or one that an
      // import supplies, does not start with a type in scope.  Then the name denotes the classpath
      // class with the binary name if the name, or a name that an import or the package makes of
      // it, is the class's canonical name, which spells its whole owner chain; then the name does
      // not denote a stub declaration with another owner chain.
      CompilationUnit cu = supertype.findCompilationUnit().orElse(null);
      Class<?> clazz =
          declaration == null
              ? classWithCanonicalName(
                  binaryName, qualifiedNameCandidates(typeName, binaryName, cu))
              : namedClasspathClass(declaration, identifiers, cu);
      // A class that a walk of the name reaches but that has another binary name, such as a member
      // type `Extra` of an ancestor of a classpath class `Mid` for a name `Holder.Mid.Extra`, does
      // not replace the stub declaration that the name denotes.
      if (clazz != null && clazz.getName().equals(binaryName) && !isDeclaredLike(stubDecl, clazz)) {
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
      // name is a guess such as `Owner$Missing`, so the class's member types and supertypes cannot
      // be read.  It is not an absent supertype, which a search could skip.  Do not abort the
      // conversion.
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
    if (clazz != null
        && (isKnownNotSimpleName(clazz, identifiers[identifiers.length - 1])
            || isKnownWrongGuess(resolved))) {
      // `binaryName` is a guess, such as `p.B$Missing` for `p.B.Missing` where the stub file
      // declares `p.B` without a member type `Missing`, and `clazz` is an unrelated class that has
      // that binary name.  Its member types are not inherited.
      return null;
    }
    return clazz;
  }

  /**
   * Returns the class on the classpath with the given binary name, if its canonical name is one of
   * the given names. A class whose canonical name is a fully qualified name is the class that the
   * name denotes, if that name is not obscured. A top-level class {@code p.Outer$Inner}, whose
   * canonical name is {@code p.Outer$Inner}, is not the class that {@code p.Outer.Inner} denotes.
   *
   * @param binaryName a binary name
   * @param names fully qualified names that a type name can stand for, as {@link
   *     #qualifiedNameCandidates} returns them
   * @return the class on the classpath with binary name {@code binaryName}, or null if there is
   *     none, it cannot be loaded or read, or its canonical name is not in {@code names}
   */
  private static @Nullable Class<?> classWithCanonicalName(
      @BinaryName String binaryName, Set<String> names) {
    try {
      Class<?> clazz = loadClass(binaryName);
      String canonicalName = clazz == null ? null : clazz.getCanonicalName();
      return canonicalName != null && names.contains(canonicalName) ? clazz : null;
    } catch (LinkageError | SecurityException e) {
      return null;
    }
  }

  /**
   * Returns the fully qualified names that a type name, written in a compilation unit of the stub
   * file where its first identifier does not name a type in scope, can stand for: the name itself,
   * as a fully qualified name, and the names that the package and imports of the compilation unit
   * make of it. For example, via {@code import p.Host.A$B.N;}, the name {@code N} can stand for
   * {@code p.Host.A$B.N}. The name denotes a class on the classpath whose canonical name is one of
   * these, rather than a type declaration of the stub file that merely has the same binary name.
   *
   * <p>The result contains only the names of the scope that supplied the name, as {@link
   * #resolveInContext} determines it: a single-type import shadows the current package, which
   * shadows an import on demand (JLS 6.4.1). So, if a single-type import yields {@code binaryName},
   * then a name that an import on demand makes, and that yields the same binary name, is not a
   * candidate. If no scope yields {@code binaryName}, then the result contains the names of every
   * scope.
   *
   * <p>A name can denote an inherited member type, whose canonical name differs from the name. For
   * example, {@code p.Sub.N} denotes {@code p.A.B.N} if {@code p.Sub} extends {@code p.A.B}. For
   * such a name, the result also contains the canonical name of the class that the name denotes.
   *
   * @param typeName a type name as written in the stub file
   * @param binaryName the binary name that resolution of {@code typeName} yields
   * @param cu the stub file's compilation unit in which {@code typeName} is written, or null for a
   *     detached node
   * @return the fully qualified names that {@code typeName} can stand for
   */
  private Set<String> qualifiedNameCandidates(
      @FullyQualifiedName String typeName,
      @BinaryName String binaryName,
      @Nullable CompilationUnit cu) {
    ImportContext context = importContext(cu);
    // The names that each scope makes of `typeName`, in the order in which `resolveInContext`
    // consults the scopes.
    List<Set<String>> scopes = new ArrayList<>();
    Set<String> singleTypeImportNames = new HashSet<>();
    for (String declName : context.singleTypeImports()) {
      String merged = mergeImport(declName, typeName);
      if (merged != null) {
        singleTypeImportNames.add(merged);
      }
    }
    scopes.add(singleTypeImportNames);
    @Identifier String[] identifiers = identifiers(typeName);
    Set<String> singleStaticImportNames = new HashSet<>();
    for (String declName : context.singleStaticImports()) {
      int lastDot = declName.lastIndexOf('.');
      if (lastDot > 0 && identifiers[0].equals(declName.substring(lastDot + 1))) {
        singleStaticImportNames.addAll(
            staticImportNameCandidates(
                declName.substring(0, lastDot), typeName, identifiers, binaryName, cu));
      }
    }
    scopes.add(singleStaticImportNames);
    if (context.pkgName() != null) {
      scopes.add(Collections.singleton(context.pkgName() + "." + typeName));
    }
    Set<String> onDemandImportNames = new HashSet<>();
    for (String prefix : context.onDemandImports()) {
      onDemandImportNames.add(prefix + "." + typeName);
    }
    scopes.add(onDemandImportNames);
    Set<String> staticOnDemandImportNames = new HashSet<>();
    for (String owner : context.staticOnDemandImports()) {
      staticOnDemandImportNames.addAll(
          staticImportNameCandidates(owner, typeName, identifiers, binaryName, cu));
    }
    scopes.add(staticOnDemandImportNames);
    scopes.add(Collections.singleton("java.lang." + typeName));
    scopes.add(Collections.singleton(typeName));

    Set<String> all = new HashSet<>();
    for (Set<String> scope : scopes) {
      Set<String> selected = new HashSet<>();
      for (String name : scope) {
        @SuppressWarnings("signature") // a fully qualified name followed by a type name
        @FullyQualifiedName String fqName = name;
        MemberName resolved;
        try {
          resolved = classBinaryName(fqName, cu);
        } catch (UndeterminedNameException | ClassFormatError e) {
          resolved = null;
        }
        if (resolved != null && binaryName.equals(resolved.binaryName())) {
          selected.add(name);
        }
        String canonicalName = canonicalNameOfMember(name, typeName, binaryName, cu);
        if (canonicalName != null) {
          selected.add(canonicalName);
        }
      }
      if (!selected.isEmpty()) {
        return selected;
      }
      all.addAll(scope);
    }
    return all;
  }

  /**
   * Returns the fully qualified names that a type name can stand for via a static import from the
   * type {@code owner}, as for {@link #qualifiedNameCandidates}: the type name qualified by {@code
   * owner} and, if the type is a class on the classpath, its canonical name. The two differ if
   * {@code owner} inherits the member type that it imports.
   *
   * @param owner the fully qualified name of the type that the static import imports from
   * @param typeName a type name as written in the stub file
   * @param identifiers {@code typeName}, split at its {@code .} separators
   * @param binaryName the binary name that resolution of {@code typeName} yields
   * @param cu the stub file's compilation unit in which {@code typeName} is written, or null
   * @return the fully qualified names that {@code typeName} can stand for, or an empty set if the
   *     static import does not yield {@code binaryName}
   */
  private Set<String> staticImportNameCandidates(
      String owner,
      String typeName,
      @Identifier String[] identifiers,
      @BinaryName String binaryName,
      @Nullable CompilationUnit cu) {
    try {
      if (binaryName.equals(staticImportJaifBinaryName(owner, identifiers, cu))) {
        return Collections.singleton(owner + "." + typeName);
      }
      Object member = staticImportMember(owner, identifiers[0], cu);
      MemberName resolved = memberChainBinaryName(member, identifiers, importPackage(cu), cu);
      if (resolved == null || !binaryName.equals(resolved.binaryName())) {
        return Collections.emptySet();
      }
      Set<String> result = new HashSet<>();
      result.add(owner + "." + typeName);
      Class<?> clazz = namedClasspathClass(member, identifiers, cu);
      String canonicalName = clazz == null ? null : clazz.getCanonicalName();
      if (canonicalName != null) {
        result.add(canonicalName);
      }
      return result;
    } catch (UndeterminedNameException | LinkageError | SecurityException e) {
      // The type that the static import makes available cannot be determined or read.
      return Collections.emptySet();
    }
  }

  /**
   * Returns the canonical name of the classpath class that a fully qualified name denotes, if the
   * name reaches the class by a search for member types, declared or inherited, and the class has
   * the given binary name.
   *
   * @param fqName a fully qualified name that a scope makes of {@code typeName}, as for {@link
   *     #qualifiedNameCandidates}. It ends with {@code typeName}, unless it is a canonical name
   *     that {@link #staticImportNameCandidates} yields.
   * @param typeName a type name as written in the stub file. The part of {@code fqName} up to and
   *     including the first identifier of {@code typeName} does not name an inherited member type,
   *     because neither a package nor a type-import-on-demand makes one available. A static import
   *     does, but {@link #staticImportNameCandidates} already yields the canonical name for it.
   * @param binaryName a binary name
   * @param cu the stub file's compilation unit in which {@code typeName} is written, or null for a
   *     detached node
   * @return the canonical name of the class on the classpath that {@code fqName} denotes; or null
   *     if {@code fqName} denotes no member type of a type that a proper prefix of it names, if it
   *     denotes a type that the stub file declares or a class whose binary name is not {@code
   *     binaryName}, or if the class that it denotes cannot be determined
   */
  @SuppressWarnings("signature") // the parts of a fully qualified name before and after a dot
  private @Nullable String canonicalNameOfMember(
      String fqName, String typeName, @BinaryName String binaryName, @Nullable CompilationUnit cu) {
    int start = fqName.length() - typeName.length();
    try {
      // The shortest prefix of `fqName` that names a type determines the type that the next
      // identifier is a member of.
      for (int dot = fqName.indexOf('.', start); dot != -1; dot = fqName.indexOf('.', dot + 1)) {
        String prefix = fqName.substring(0, dot);
        // A type that the stub file declares takes precedence over a class on the classpath.
        Object type = cu == null ? null : stubDeclarationOfName(cu, prefix);
        if (type == null) {
          type = importedOwner(prefix);
        }
        if (type != null) {
          // The first identifier is the simple name of `type`.
          String nameFromType = fqName.substring(prefix.lastIndexOf('.') + 1);
          Class<?> clazz = namedClasspathClass(type, identifiers(nameFromType), cu);
          return clazz != null && clazz.getName().equals(binaryName)
              ? clazz.getCanonicalName()
              : null;
        }
      }
    } catch (UndeterminedNameException | LinkageError | SecurityException e) {
      // The class that `fqName` denotes cannot be determined.
      return null;
    }
    return null;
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
   * @return true if the classpath has a class file for {@code binaryName}, or if the class loader
   *     refuses to look for one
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
   * Returns the class on the classpath that {@code identifiers} names, if each identifier after the
   * first names a member type, declared or inherited, of the type that the preceding identifiers
   * name, and the last one, or {@code declaration} if there is only one identifier, is a class on
   * the classpath rather than a type that the stub file declares.
   *
   * @param declaration the type that the first element of {@code identifiers} denotes, as {@link
   *     #enclosingDeclaration} returns it
   * @param identifiers a type name that has been split at its {@code .} separators
   * @param cu the stub file's compilation unit in which the name is written, as for {@link
   *     #classMemberType}, or null
   * @return the class on the classpath that {@code identifiers} names, or null if it names a type
   *     that the stub file declares, or if an identifier names no member type or one that cannot be
   *     determined
   */
  private @Nullable Class<?> namedClasspathClass(
      @Nullable Object declaration,
      @Identifier String[] identifiers,
      @Nullable CompilationUnit cu) {
    // Search as `classBinaryNameOrThrow` does, checking use-site access in the package of `cu`.
    String usePackage = importPackage(cu);
    Object type = declaration;
    // A member type of a classpath class can be a type that the stub file declares, such as one
    // that the class inherits from a stub-declared supertype, so the steps can alternate.
    for (int i = 1; i < identifiers.length; i++) {
      if (type instanceof TypeDeclaration<?> typeDecl) {
        type = memberType(typeDecl, identifiers[i], usePackage);
      } else if (type instanceof Class<?> enclosingClass) {
        type = classMemberType(enclosingClass, identifiers[i], usePackage, cu);
      } else {
        // There is no such member type, or it is undetermined or cannot be loaded.
        return null;
      }
    }
    return type instanceof Class<?> clazz ? clazz : null;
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
  private @Nullable TypeDeclaration<?> stubDeclarationOfBinaryName(
      Node node, @BinaryName String binaryName) {
    return stubDeclarationOfBinaryName(node.findCompilationUnit().orElse(null), binaryName);
  }

  /**
   * Returns the type declaration of the stub file whose binary name is {@code binaryName}, as
   * {@link #stubDeclarationOfBinaryName(Node, String)} does.
   *
   * @param cu the compilation unit of the stub file in which to seek a type in the unnamed package,
   *     or null not to seek a type in the unnamed package
   * @param binaryName a binary name
   * @return the type declaration of the stub file whose binary name is {@code binaryName}, or null
   *     if there is none
   */
  private @Nullable TypeDeclaration<?> stubDeclarationOfBinaryName(
      @Nullable CompilationUnit cu, @BinaryName String binaryName) {
    return stubDeclarationOfBinaryName(cu, binaryName, decl -> true);
  }

  /**
   * Returns a type declaration of the stub file that has the given binary name and that satisfies
   * {@code accept}, as {@link #stubDeclarationOfBinaryName(CompilationUnit, String)} does. When
   * several declarations have the binary name, such as a member type {@code p.Outer.Inner} and a
   * top-level type {@code p.Outer$Inner}, the search continues past one that {@code accept}
   * rejects.
   *
   * @param cu the compilation unit of the stub file in which to seek a type in the unnamed package,
   *     or null not to seek a type in the unnamed package
   * @param binaryName a binary name
   * @param accept which declarations to return
   * @return a type declaration of the stub file whose binary name is {@code binaryName} and that
   *     satisfies {@code accept}, or null if there is none
   */
  @SuppressWarnings("signature") // a binary name's package, and the identifiers between `$`s
  private @Nullable TypeDeclaration<?> stubDeclarationOfBinaryName(
      @Nullable CompilationUnit cu,
      @BinaryName String binaryName,
      Predicate<TypeDeclaration<?>> accept) {
    int lastDot = binaryName.lastIndexOf('.');
    String pkg = lastDot < 0 ? null : binaryName.substring(0, lastDot);
    String nameInPackage = binaryName.substring(lastDot + 1);
    int end = -1;
    do {
      end = nameInPackage.indexOf('$', end + 1);
      if (end < 0) {
        end = nameInPackage.length();
      }
      TypeDeclaration<?> topLevel = stubTopLevelType(cu, pkg, nameInPackage.substring(0, end));
      if (topLevel != null) {
        TypeDeclaration<?> result =
            memberDeclarationOfBinaryName(topLevel, nameInPackage, end, accept);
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
   * @param accept which declarations to return
   * @return a type declaration whose binary name without its package is {@code nameInPackage} and
   *     that satisfies {@code accept}, or null if there is none
   */
  @SuppressWarnings("signature") // the identifiers between `$`s of a binary name
  private @Nullable TypeDeclaration<?> memberDeclarationOfBinaryName(
      TypeDeclaration<?> declaration,
      String nameInPackage,
      int start,
      Predicate<TypeDeclaration<?>> accept) {
    if (start == nameInPackage.length()) {
      return accept.test(declaration) ? declaration : null;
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
        TypeDeclaration<?> result =
            memberDeclarationOfBinaryName(member, nameInPackage, end, accept);
        if (result != null) {
          return result;
        }
      }
    } while (end < nameInPackage.length());
    return null;
  }

  /**
   * Returns the binary name that a type name most likely refers to, for a type name for which
   * resolution finds no type. This method does not apply to a name whose type cannot be determined
   * (see {@link UndeterminedNameException}). Because such a name does not indicate which of its
   * dot-separated components are package names and which are class names, this method uses the Java
   * convention that a package name starts with a lowercase letter and a class name starts with an
   * uppercase letter. A name whose first identifier a single-type import names is qualified by that
   * import. Any other name with no package name is assumed to refer to the package of the
   * compilation unit in which it is written, unless its first identifier names a type that is not
   * in that package. In that case, this method returns the name as it is written.
   *
   * @param typeName a type name that resolution failed on
   * @param cu the compilation unit in which {@code typeName} is written, or null if it is not in
   *     any compilation unit
   * @return the binary name that {@code typeName} most likely refers to, or {@code typeName}
   * @throws UndeterminedNameException if the type that the first identifier of {@code typeName}
   *     names, or whether it names one, cannot be determined
   */
  private String unresolvedBinaryName(
      @FullyQualifiedName String typeName, @Nullable CompilationUnit cu) {
    ImportContext context = importContext(cu);
    for (String declName : context.singleTypeImports()) {
      String qualifiedName = mergeImport(declName, typeName);
      // An unchanged name is an import of a type in the unnamed package, which gives no package.
      if (qualifiedName != null && !qualifiedName.equals(typeName)) {
        // The import is fully qualified, so do not qualify the result by the stub file's package.
        return splitBinaryName(qualifiedName, null);
      }
    }
    String pkgName = context.pkgName();
    @Identifier String[] identifiers = identifiers(typeName);
    if (identifiers.length > 1) {
      MemberName first = resolve(identifiers[0], cu);
      if (first != null
          && !first
              .binaryName()
              .equals(pkgName == null ? identifiers[0] : pkgName + "." + identifiers[0])) {
        // The first identifier names a type that is not in the package `pkgName`, such as
        // `String` in `String.Missing`.  So, a guess that uses `pkgName` would be wrong.
        return typeName;
      }
    }
    return splitBinaryName(typeName, pkgName);
  }

  /**
   * Returns the binary name that a type name most likely refers to, using the Java convention that
   * a package name starts with a lowercase letter and a class name starts with an uppercase letter.
   *
   * @param typeName a type name
   * @param defaultPackage the package of {@code typeName} if it has no package name, or null
   * @return the binary name that {@code typeName} most likely refers to
   */
  private static String splitBinaryName(String typeName, @Nullable String defaultPackage) {
    String[] identifiers = typeName.split("\\.", -1);
    // The index of the outermost class name; every identifier before it is a package name.
    int outermostClass = 0;
    while (outermostClass < identifiers.length - 1
        && !startsWithUppercase(identifiers[outermostClass])) {
      outermostClass++;
    }
    StringBuilder result = new StringBuilder();
    if (outermostClass == 0 && defaultPackage != null) {
      // The name has no package name, so it refers to the default package.
      result.append(defaultPackage).append('.');
    }
    for (int i = 0; i < identifiers.length; i++) {
      if (i > 0) {
        result.append(i <= outermostClass ? '.' : '$');
      }
      result.append(identifiers[i]);
    }
    return result.toString();
  }

  /**
   * Returns true if {@code identifier} starts with an uppercase letter.
   *
   * @param identifier an identifier
   * @return true if {@code identifier} starts with an uppercase letter
   */
  private static boolean startsWithUppercase(String identifier) {
    return !identifier.isEmpty() && Character.isUpperCase(identifier.codePointAt(0));
  }

  /**
   * Returns the binary name of the class that a fully qualified name refers to, or null if no such
   * class can be loaded and the input JAIF file defines no such annotation interface. A fully
   * qualified name does not indicate which of its dot-separated components are packages and which
   * are enclosing classes, so this method tries each possibility, starting with the one that has
   * the fewest enclosing classes. It skips a definition in the input JAIF file if the stub file or
   * a class file contradicts the nesting that the definition's binary name suggests, as {@link
   * #stubContradictsMemberChain} and {@link #isPossibleMemberChain} determine, such as that of a
   * top-level annotation interface {@code q.Outer$A} for the name {@code q.Outer.A}, or that of a
   * member {@code q.Outer$A$N} of a top-level class {@code q.Outer$A} for the name {@code
   * q.Outer.A.N}.
   *
   * @param fqName a fully qualified class name
   * @return the binary name of the class that {@code fqName} refers to, or null
   */
  @SuppressWarnings("signature") // string manipulation of signature strings
  private @Nullable @BinaryName String loadClassBinaryName(String fqName) {
    @Identifier String[] identifiers = identifiers(fqName);
    // The first `start` identifiers name a package and a top-level type, and the others name member
    // types.
    int start = identifiers.length;
    StringBuilder candidate = new StringBuilder(fqName);
    int dot = candidate.length();
    while (true) {
      String binaryName = candidate.toString();
      if (classExists(binaryName)
          && !(isJaifDefined(binaryName)
              && (stubContradictsMemberChain(fqName.substring(0, dot), identifiers, start)
                  || !isPossibleMemberChain(fqName.substring(0, dot), identifiers, start)))) {
        return binaryName;
      }
      dot = candidate.lastIndexOf(".", dot - 1);
      if (dot < 0) {
        return null;
      }
      candidate.setCharAt(dot, '$');
      start--;
    }
  }

  /**
   * Returns true if a class can be loaded or is an annotation interface that the input JAIF file
   * defines.
   *
   * @param binaryName a class's binary name
   * @return true if {@code binaryName} can be loaded or the input JAIF file defines it
   */
  private boolean classExists(@BinaryName String binaryName) {
    return isJaifDefined(binaryName) || loadClass(binaryName) != null;
  }

  /**
   * Returns true if the input JAIF file defines an annotation interface with the given binary name.
   *
   * @param binaryName a class's binary name
   * @return true if the input JAIF file defines an annotation interface named {@code binaryName}
   */
  private boolean isJaifDefined(String binaryName) {
    AnnotationDef def = annotationDefs.get(binaryName);
    // `annotationDefs` also maps an unambiguous simple name to its definition.
    return def != null && def.name.equals(binaryName);
  }

  /**
   * Combines a single-type import or a single-static-import with a partially qualified name,
   * yielding a fully qualified name.
   *
   * @param importName the type that a single-type import imports, such as {@code java.util.Map}, or
   *     the member that a single-static-import imports, such as {@code java.util.Map.Entry}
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
      // A single import makes available only the simple name of the type or member that it
      // imports, so it cannot supply a prefix for any other name.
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
   *     it is malformed or its version is too new for this JVM, or if the class is its own
   *     superclass or superinterface. Such a class exists but its contents are unknown, so a caller
   *     must not treat it as absent.
   */
  private static @Nullable Class<?> loadClass(@ClassGetName String className) {
    try {
      return loadClassIfPresent(className);
    } catch (ClassFormatError e) {
      // A class whose class file cannot be read, such as one that is malformed or compiled for a
      // newer JDK, is not absent; see the method documentation.
      throw e;
    } catch (ClassCircularityError e) {
      // The class is its own superclass or superinterface, so it is not absent, but it cannot be
      // read.  Throw a ClassFormatError, so that callers handle it like any other class whose
      // class file is invalid.
      ClassFormatError unreadable = new ClassFormatError(className + " is its own supertype");
      unreadable.initCause(e);
      throw unreadable;
    } catch (LinkageError | SecurityException e) {
      // Any other LinkageError, such as a NoClassDefFoundError or an IncompatibleClassChangeError,
      // means that the class cannot be linked.
      return null;
    }
  }

  /**
   * Finds the {@link Class} corresponding to a name. Unlike {@link #loadClass}, this method
   * distinguishes a class that is absent from one that is present but cannot be loaded.
   *
   * @param className a class name
   * @return the {@link Class} object corresponding to {@code className}, or null if there is no
   *     class file for {@code className}
   * @throws LinkageError if the class file of {@code className} cannot be read, or the class cannot
   *     be linked, such as because a class that it depends on is not found or is incompatible with
   *     it
   * @throws SecurityException if the class loader refuses to load the class
   */
  private static @Nullable Class<?> loadClassIfPresent(@ClassGetName String className) {
    assert className != null;
    try {
      return Class.forName(className, false, ToIndexFileConverter.class.getClassLoader());
    } catch (ClassNotFoundException e) {
      return null;
    }
  }
}
