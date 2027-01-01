package org.checkerframework.framework.type;

// The imports from com.sun are all @jdk.Exported and therefore somewhat safe to use.
// Try to avoid using non-@jdk.Exported classes.

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BindingPatternTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.Tree.Kind;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import com.sun.tools.javac.util.Options;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Target;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.Name;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import org.checkerframework.afu.scenelib.el.AMethod;
import org.checkerframework.checker.formatter.qual.FormatMethod;
import org.checkerframework.checker.initialization.qual.UnderInitialization;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.signature.qual.CanonicalName;
import org.checkerframework.checker.signature.qual.FullyQualifiedName;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.common.reflection.DefaultReflectionResolver;
import org.checkerframework.common.reflection.MethodValAnnotatedTypeFactory;
import org.checkerframework.common.reflection.MethodValChecker;
import org.checkerframework.common.reflection.ReflectionResolver;
import org.checkerframework.common.reflection.qual.MethodVal;
import org.checkerframework.common.wholeprograminference.WholeProgramInference;
import org.checkerframework.common.wholeprograminference.WholeProgramInferenceImplementation;
import org.checkerframework.common.wholeprograminference.WholeProgramInferenceJavaParserStorage;
import org.checkerframework.common.wholeprograminference.WholeProgramInferenceJavaParserStorage.InferredDeclared;
import org.checkerframework.common.wholeprograminference.WholeProgramInferenceScenesStorage;
import org.checkerframework.dataflow.analysis.Analysis;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.framework.qual.AnnotatedFor;
import org.checkerframework.framework.qual.DoesNotUnrefineReceiver;
import org.checkerframework.framework.qual.EnsuresQualifier;
import org.checkerframework.framework.qual.EnsuresQualifierIf;
import org.checkerframework.framework.qual.FieldInvariant;
import org.checkerframework.framework.qual.FromStubFile;
import org.checkerframework.framework.qual.HasQualifierParameter;
import org.checkerframework.framework.qual.InheritedAnnotation;
import org.checkerframework.framework.qual.NoQualifierParameter;
import org.checkerframework.framework.qual.RequiresQualifier;
import org.checkerframework.framework.source.SourceChecker;
import org.checkerframework.framework.stub.AnnotationFileElementTypes;
import org.checkerframework.framework.stub.AnnotationFileResource;
import org.checkerframework.framework.stub.AnnotationFileUtil;
import org.checkerframework.framework.stub.FileAnnotationFileResource;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedNullType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedPrimitiveType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.visitor.AnnotatedTypeCombiner;
import org.checkerframework.framework.type.visitor.SimpleAnnotatedTypeScanner;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.AnnotatedTypes.TypeArguments;
import org.checkerframework.framework.util.CheckerMain;
import org.checkerframework.framework.util.FieldInvariants;
import org.checkerframework.framework.util.TreePathCacher;
import org.checkerframework.framework.util.TypeInformationPresenter;
import org.checkerframework.framework.util.typeinference8.DefaultTypeArgumentInference;
import org.checkerframework.framework.util.typeinference8.RecordPatternTypeInference;
import org.checkerframework.framework.util.typeinference8.TypeArgumentInference;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationFormatter;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.DefaultAnnotationFormatter;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.SystemUtil;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TreeUtilsAfterJava17.DeconstructionPatternUtils;
import org.checkerframework.javacutil.TreeUtilsAfterJava17.PatternCaseLabelUtils;
import org.checkerframework.javacutil.TypeAnnotationUtils;
import org.checkerframework.javacutil.TypeKindUtils;
import org.checkerframework.javacutil.TypeSystemError;
import org.checkerframework.javacutil.TypesUtils;
import org.checkerframework.javacutil.UserError;
import org.checkerframework.javacutil.trees.DetachedVarSymbol;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.ImmutableTypes;
import org.plumelib.util.MapsP;
import org.plumelib.util.StringsP;
import org.plumelib.util.SystemP;

/**
 * The methods of this class take an element or AST node, and return the annotated type as an {@link
 * AnnotatedTypeMirror}. The methods are:
 *
 * <ul>
 *   <li>{@link #getAnnotatedType(ClassTree)}
 *   <li>{@link #getAnnotatedType(MethodTree)}
 *   <li>{@link #getAnnotatedType(Tree)}
 *   <li>{@link #getAnnotatedTypeFromTypeTree(Tree)}
 *   <li>{@link #getAnnotatedType(TypeElement)}
 *   <li>{@link #getAnnotatedType(ExecutableElement)}
 *   <li>{@link #getAnnotatedType(Element)}
 * </ul>
 *
 * This implementation only adds qualifiers explicitly specified by the programmer. Subclasses
 * override {@link #addComputedTypeAnnotations} to add defaults, flow-sensitive refinement, and
 * type-system-specific rules.
 *
 * <p>Unless otherwise indicated, each public method in this class returns a "fully annotated" type,
 * which is one that has an annotation in all positions.
 *
 * <p>Type system checker writers might need to subclass this class, to add default qualifiers
 * according to the type system semantics. Subclasses should especially override {@link
 * #addComputedTypeAnnotations(Element, AnnotatedTypeMirror)} and {@link
 * #addComputedTypeAnnotations(Tree, AnnotatedTypeMirror)} to handle default annotations. (Also,
 * {@link #addDefaultAnnotations(AnnotatedTypeMirror)} adds annotations, but that method is a
 * workaround for <a href="https://github.com/typetools/checker-framework/issues/979">Issue
 * 979</a>.)
 *
 * @checker_framework.manual #creating-a-checker How to write a checker plug-in
 */
public class AnnotatedTypeFactory implements AnnotationProvider {

  /** If true, output verbose, low-level debugging messages about {@link #getAnnotatedType}. */
  public static final boolean debugGat = false;

  /** If true, print verbose debugging messages about stub files. */
  private final boolean debugStubParser;

  /** The {@link Trees} instance to use for tree node path finding. */
  protected final Trees trees;

  /** Optional! The AST of the source file being operated on. */
  // TODO: when should root be null? What are the use cases?
  // None of the existing test checkers has a null root.
  // Should not be modified between calls to "visit".
  protected @Nullable CompilationUnitTree root;

  /** The processing environment to use for accessing compiler internals. */
  protected final ProcessingEnvironment processingEnv;

  /** Utility class for working with {@link Element}s. */
  protected final Elements elements;

  /** Utility class for working with {@link TypeMirror}s. */
  public final Types types;

  /**
   * A TreePath to the current tree that an external "visitor" is visiting. The visitor is either a
   * subclass of {@link BaseTypeVisitor} or {@link
   * org.checkerframework.framework.flow.CFAbstractTransfer}.
   */
  private @Nullable TreePath visitorTreePath;

  // These variables cannot be static because they depend on the ProcessingEnvironment.
  /** The AnnotatedFor.value argument/element. */
  protected final ExecutableElement annotatedForValueElement;

  /** The DoesNotUnrefineReceiver.value argument/element. */
  protected final ExecutableElement doesNotUnrefineReceiverValueElement;

  /** The EnsuresQualifier.expression field/element. */
  protected final ExecutableElement ensuresQualifierExpressionElement;

  /** The EnsuresQualifier.List.value field/element. */
  protected final ExecutableElement ensuresQualifierListValueElement;

  /** The EnsuresQualifierIf.expression field/element. */
  protected final ExecutableElement ensuresQualifierIfExpressionElement;

  /** The EnsuresQualifierIf.result argument/element. */
  protected final ExecutableElement ensuresQualifierIfResultElement;

  /** The EnsuresQualifierIf.List.value field/element. */
  protected final ExecutableElement ensuresQualifierIfListValueElement;

  /** The FieldInvariant.field argument/element. */
  protected final ExecutableElement fieldInvariantFieldElement;

  /** The FieldInvariant.qualifier argument/element. */
  protected final ExecutableElement fieldInvariantQualifierElement;

  /** The HasQualifierParameter.value field/element. */
  protected final ExecutableElement hasQualifierParameterValueElement;

  /** The MethodVal.className argument/element. */
  public final ExecutableElement methodValClassNameElement;

  /** The MethodVal.methodName argument/element. */
  public final ExecutableElement methodValMethodNameElement;

  /** The MethodVal.params argument/element. */
  public final ExecutableElement methodValParamsElement;

  /** The NoQualifierParameter.value field/element. */
  protected final ExecutableElement noQualifierParameterValueElement;

  /** The RequiresQualifier.expression field/element. */
  protected final ExecutableElement requiresQualifierExpressionElement;

  /** The RequiresQualifier.List.value field/element. */
  protected final ExecutableElement requiresQualifierListValueElement;

  /** The SideEffectsOnly.value field/element. */
  protected final ExecutableElement sideEffectsOnlyValueElement;

  /** The RequiresQualifier type. */
  protected final TypeMirror requiresQualifierTM;

  /** The RequiresQualifier.List type. */
  protected final TypeMirror requiresQualifierListTM;

  /** The EnsuresQualifier type. */
  protected final TypeMirror ensuresQualifierTM;

  /** The EnsuresQualifier.List type. */
  protected final TypeMirror ensuresQualifierListTM;

  /** The EnsuresQualifierIf type. */
  protected final TypeMirror ensuresQualifierIfTM;

  /** The EnsuresQualifierIf.List type. */
  protected final TypeMirror ensuresQualifierIfListTM;

  // ===== postInit()-initialized fields ====
  // Note: qualHierarchy and typeHierarchy are both initialized in postInit().
  // This means, they cannot be final and cannot be referred to in any subclass
  // constructor or method until after postInit is called

  /** Represents the annotation relations. */
  // This field cannot be final because it is set in `postInit()`.
  protected QualifierHierarchy qualHierarchy;

  /** Represents the type relations. */
  // This field cannot be final because it is set in `postInit()`.
  protected TypeHierarchy typeHierarchy;

  /** Performs whole-program inference. If null, whole-program inference is disabled. */
  private final @Nullable WholeProgramInference wholeProgramInference;

  /**
   * This formatter is used for converting AnnotatedTypeMirrors to Strings. This formatter will be
   * used by all AnnotatedTypeMirrors created by this factory in their toString methods.
   */
  protected final AnnotatedTypeFormatter typeFormatter;

  /**
   * Annotation formatter is used to format AnnotationMirrors. It is primarily used by SourceChecker
   * when generating error messages.
   */
  private final AnnotationFormatter annotationFormatter;

  /** Holds the qualifier upper bounds for type uses. */
  protected QualifierUpperBounds qualifierUpperBounds;

  /**
   * Provides a utility method to substitute arguments for their type variables. Field should be
   * final, but can only be set in postInit, because subtypes might need other state to be
   * initialized first.
   */
  protected TypeVariableSubstitutor typeVarSubstitutor;

  /** Provides a utility method to infer type arguments. */
  protected TypeArgumentInference typeArgumentInference;

  /**
   * Caches the supported type qualifier classes. Call {@link #getSupportedTypeQualifiers()} instead
   * of using this field directly, as it might not have been initialized.
   */
  private @MonotonicNonNull Set<Class<? extends Annotation>> supportedQuals = null;

  /**
   * Caches the fully-qualified names of the classes in {@link #supportedQuals}. Call {@link
   * #getSupportedTypeQualifierNames()} instead of using this field directly, as it might not have
   * been initialized.
   */
  private @MonotonicNonNull Set<@CanonicalName String> supportedQualNames = null;

  /** Parses stub files and stores annotations on public elements from stub files. */
  public final AnnotationFileElementTypes stubTypes;

  /** Parses ajava files and stores annotations on public elements from ajava files. */
  public final AnnotationFileElementTypes ajavaTypes;

  /**
   * If type checking a Java file, stores annotations read from an ajava file for that class if one
   * exists. Unlike {@link #ajavaTypes}, which only stores annotations on public elements, this
   * stores annotations on all element locations such as in anonymous class bodies.
   */
  protected @Nullable AnnotationFileElementTypes currentFileAjavaTypes;

  /**
   * Maps the real path (see {@link AnnotationFileUtil#realPath}) of each archive named by the
   * {@code -Aajava} command-line option to the ajava files in it for this checker, keyed by
   * normalized entry name (see {@link AnnotationFileUtil#archiveEntries}). Each archive is read
   * once, rather than once per compilation unit.
   */
  private final Map<File, Map<String, List<AnnotationFileResource>>> ajavaArchiveEntries =
      new HashMap<>();

  /**
   * A cache used to store elements whose declaration annotations have already been stored by
   * calling the method {@link #getDeclAnnotations(Element)}.
   */
  private final Map<Element, AnnotationMirrorSet> cacheDeclAnnos;

  /**
   * A set containing declaration annotations that should be inherited. A declaration annotation
   * will be inherited if it is in this set, or if it has the meta-annotation @InheritedAnnotation.
   */
  private final AnnotationMirrorSet inheritedAnnotations = new AnnotationMirrorSet();

  /**
   * Maps a method to the {@code @SideEffectsOnly} expressions that it inherits from the methods it
   * overrides: a map from a method declaration to the expressions written in the
   * {@code @SideEffectsOnly} annotation on that declaration. A method that inherits no such
   * expression has no entry.
   *
   * <p>The declaring method is retained, rather than just the expression strings, because each
   * expression must be parsed in the scope of the method that declares it; see {@link
   * #getSideEffectsOnlyExpressionMap}.
   *
   * <p>{@link #inheritOverriddenDeclAnnos} populates this map, in lockstep with {@link
   * #cacheDeclAnnos}, so an entry is present only after {@link #getDeclAnnotations} has been called
   * on the method.
   */
  private final Map<ExecutableElement, Map<ExecutableElement, List<String>>>
      inheritedSideEffectsOnlyExpressions = new HashMap<>();

  /** The checker to use for option handling and resource management. */
  protected final BaseTypeChecker checker;

  /** Map keys are canonical names of aliased annotations. */
  private final Map<@FullyQualifiedName String, Alias> aliases = new HashMap<>();

  /**
   * Scans all parts of the {@link AnnotatedTypeMirror} so that all of its fields are initialized.
   */
  private final SimpleAnnotatedTypeScanner<Void, Void> atmInitializer =
      new SimpleAnnotatedTypeScanner<>((type1, q) -> null);

  /**
   * True if all methods should be assumed to be @SideEffectFree, for the purposes of
   * org.checkerframework.dataflow analysis.
   */
  private final boolean assumeSideEffectFree;

  /**
   * True if all methods should be assumed to be @Deterministic, for the purposes of
   * org.checkerframework.dataflow analysis.
   */
  private final boolean assumeDeterministic;

  /**
   * True if all getter methods should be assumed to be @Pure, for the purposes of
   * org.checkerframework.dataflow analysis.
   */
  private final boolean assumePureGetters;

  /** True if -AmergeStubsWithSource was provided on the command line. */
  private final boolean mergeStubsWithSource;

  /**
   * Initializes all fields of {@code type}.
   *
   * @param type annotated type mirror
   */
  public void initializeAtm(AnnotatedTypeMirror type) {
    atmInitializer.visit(type);
  }

  /**
   * Information about one annotation alias.
   *
   * <p>The information is either an AnnotationMirror that can be used directly, or information for
   * a builder (name and fields not to copy); see checkRep.
   */
  private static class Alias {
    /** The canonical annotation (or null if copyElements == true). */
    final AnnotationMirror canonical;

    /** True if elements should be copied over when translating to the canonical annotation. */
    final boolean copyElements;

    /** The canonical annotation name (or null if copyElements == false). */
    final @CanonicalName String canonicalName;

    /** Which elements should not be copied over (or null if copyElements == false). */
    final String[] ignorableElements;

    /**
     * Creates an Alias with the given components.
     *
     * @param aliasName the alias name; only used for debugging
     * @param canonical the canonical annotation
     * @param copyElements true if elements should be copied over when translating to the canonical
     *     annotation
     * @param canonicalName the canonical annotation name (or null if copyElements == false)
     * @param ignorableElements elements that should not be copied over
     */
    Alias(
        String aliasName,
        AnnotationMirror canonical,
        boolean copyElements,
        @Nullable @CanonicalName String canonicalName,
        String[] ignorableElements) {
      this.canonical = canonical;
      this.copyElements = copyElements;
      this.canonicalName = canonicalName;
      this.ignorableElements = ignorableElements;
      checkRep(aliasName);
    }

    /**
     * Throws an exception if this object is malformed.
     *
     * @param aliasName the alias name; only used for diagnostic messages
     */
    void checkRep(String aliasName) {
      if (copyElements) {
        if (!(canonical == null && canonicalName != null && ignorableElements != null)) {
          throw new BugInCF(
              "Bad Alias for %s: [canonical=%s] copyElements=%s canonicalName=%s"
                  + " ignorableElements=%s",
              aliasName, canonical, copyElements, canonicalName, ignorableElements);
        }
      } else {
        if (!(canonical != null && canonicalName == null && ignorableElements == null)) {
          throw new BugInCF(
              "Bad Alias for %s: canonical=%s copyElements=%s [canonicalName=%s"
                  + " ignorableElements=%s]",
              aliasName, canonical, copyElements, canonicalName, ignorableElements);
        }
      }
    }
  }

  /**
   * The annotation mirror to use for a canonical declaration annotation, and the classes of the
   * annotations that are aliases for it.
   *
   * @param annotationToUse the annotation mirror to use in place of any of the aliases
   * @param aliases the classes of the annotations that are aliases for the canonical annotation
   */
  private record DeclAliasInfo(
      AnnotationMirror annotationToUse, Set<Class<? extends Annotation>> aliases) {}

  /**
   * A map from the class of an annotation to the set of classes for annotations with the same
   * meaning, as well as the annotation mirror that should be used.
   */
  private final Map<Class<? extends Annotation>, DeclAliasInfo> declAliases = new HashMap<>();

  /** Unique ID counter; for debugging purposes. */
  private static int uidCounter = 0;

  /** Unique ID of the current object; for debugging purposes. */
  public final int uid;

  /**
   * Object that is used to resolve reflective method calls, if reflection resolution is turned on.
   */
  protected ReflectionResolver reflectionResolver;

  /** This loads type annotation classes via reflective lookup. */
  protected AnnotationClassLoader loader;

  /**
   * Which whole-program inference output format to use, if doing whole-program inference. This
   * variable would be final, but it is not set unless WPI is enabled.
   */
  public WholeProgramInference.OutputFormat wpiOutputFormat;

  /**
   * True if results should be cached. This means that ATM.deepCopy() will be called. ATM.deepCopy()
   * used to (and perhaps still does) side effect the ATM being copied. So setting this to false is
   * not equivalent to setting shouldReadCache to false.
   */
  public boolean shouldCache;

  /** Size of LRU cache if one isn't specified using the atfCacheSize option. */
  public static final int DEFAULT_CACHE_SIZE = 300;

  /** Mapping from a Tree to its annotated type; defaults have been applied. */
  private final Map<Tree, AnnotatedTypeMirror> classAndMethodTreeCache;

  /**
   * Mapping from an expression tree to its annotated type; before defaults are applied, just what
   * the programmer wrote.
   */
  protected final Map<Tree, AnnotatedTypeMirror> fromExpressionTreeCache;

  /**
   * Mapping from a member tree to its annotated type; before defaults are applied, just what the
   * programmer wrote.
   */
  protected final Map<Tree, AnnotatedTypeMirror> fromMemberTreeCache;

  /**
   * Mapping from a record pattern to the most recent result of inferring its type. A cached result
   * is valid only while the type that the record pattern is matched against equals the result's
   * {@code matchedType()}; that type can differ at different points in the dataflow analysis.
   * Created by the first inference if {@link #shouldCache} is true; null until then.
   */
  private @MonotonicNonNull Map<Tree, RecordPatternTypeInference.Result>
      recordPatternTypeInferenceCache;

  /**
   * Compares two types by their primary annotations and the primary annotations of the types nested
   * in them (type arguments, array component types, and bounds), but not by their underlying types.
   */
  private static final EqualityAtmComparer ANNOTATION_EQUALITY_COMPARER =
      new EqualityAtmComparer() {
        @Override
        protected boolean compare(AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
          return arePrimaryAnnosEqual(type1, type2);
        }
      };

  /**
   * Mapping from a type tree to its annotated type; before defaults are applied, just what the
   * programmer wrote.
   */
  protected final Map<Tree, AnnotatedTypeMirror> fromTypeTreeCache;

  /**
   * Mapping from an Element to its annotated type; before defaults are applied, just what the
   * programmer wrote.
   */
  private final Map<Element, AnnotatedTypeMirror> elementCache;

  /** Mapping from an Element to the source Tree of the declaration. */
  private final Map<Element, Tree> elementToTreeCache;

  /**
   * Maps an implicitly typed lambda parameter to the type that type argument inference determined
   * for it.
   *
   * <p>A lambda parameter's type is the corresponding parameter type of the function type derived
   * from the lambda's target type, which for a lambda that is an argument of a generic invocation
   * is known only to that invocation's inference. Without this map, a later request for the
   * parameter's type re-derives the target type by re-running that inference, and if some inference
   * is still in progress the re-run can answer with types that still mention inference variables,
   * or two invocations can end up waiting on each other.
   *
   * <p>Only types from a completed inference are recorded, and only when they are proper; a
   * provisional type must never be recorded, or a lambda body is type-checked against it.
   *
   * @see #recordLambdaParameterType(VariableElement, AnnotatedTypeMirror)
   */
  private final Map<VariableElement, AnnotatedTypeMirror> lambdaParamTypes = new HashMap<>();

  /**
   * Compares lambda parameter types. Used by {@link #recordLambdaParameterType} to decide whether a
   * lambda parameter's type changed.
   */
  private final SameTypeAtmComparer lambdaParamTypeComparer;

  /** Mapping from a Tree to its TreePath. Shared between all instances. */
  private final TreePathCacher treePathCache;

  /**
   * Mapping from CFG-generated trees to their enclosing elements.
   *
   * <p>Do not read or write this field directly; use {@link #artificialTreeMap} instead. When
   * subcheckers share control flow graphs, they also share the artificial trees in them, so only
   * the ultimate parent checker's map is used. This field is populated only in the factory that
   * {@link #artificialTreeMap} directs writes to.
   */
  protected final Map<Tree, Element> artificialTreeToEnclosingElementMap;

  /** If true, ignore type arguments from raw types. */
  public final boolean ignoreRawTypeArguments;

  /** The Object.getClass method. */
  protected final ExecutableElement objectGetClass;

  /** Size of the annotationClassNames cache. */
  private static final int ANNOTATION_CACHE_SIZE = 500;

  /** Maps classes representing AnnotationMirrors to their canonical names. */
  private final Map<Class<? extends Annotation>, @CanonicalName String> annotationClassNames;

  /** An annotated type of the declaration of {@link Iterable} without any annotations. */
  private AnnotatedDeclaredType iterableDeclType;

  /**
   * If the option "lspTypeInfo" is defined, this presenter will report the type information of
   * every type-checked class. This information can be visualized by an editor/IDE that supports
   * LSP.
   */
  protected final TypeInformationPresenter typeInformationPresenter;

  /**
   * Constructs a factory from the given checker.
   *
   * <p>A subclass must call postInit at the end of its constructor. postInit must be the last call
   * in the constructor or else types from stub files might not be created as expected.
   *
   * @param checker the {@link SourceChecker} to which this factory belongs
   */
  @SuppressWarnings("this-escape")
  public AnnotatedTypeFactory(BaseTypeChecker checker) {
    uid = ++uidCounter;
    this.processingEnv = checker.getProcessingEnvironment();
    this.checker = checker;
    this.lambdaParamTypeComparer = new SameTypeAtmComparer(processingEnv);
    this.assumeSideEffectFree =
        checker.hasOption("assumeSideEffectFree") || checker.hasOption("assumePure");
    this.assumeDeterministic =
        checker.hasOption("assumeDeterministic") || checker.hasOption("assumePure");
    this.assumePureGetters = checker.hasOption("assumePureGetters");

    this.trees = Trees.instance(processingEnv);
    this.elements = processingEnv.getElementUtils();
    this.types = processingEnv.getTypeUtils();

    this.stubTypes = new AnnotationFileElementTypes(this);
    this.ajavaTypes = new AnnotationFileElementTypes(this);
    this.currentFileAjavaTypes = null;

    this.cacheDeclAnnos = new HashMap<>();

    this.artificialTreeToEnclosingElementMap = new HashMap<>();
    // get the shared instance from the checker
    this.treePathCache = checker.getTreePathCacher();

    this.shouldCache = !checker.hasOption("atfDoNotCache");
    if (shouldCache) {
      int cacheSize = getCacheSize();
      this.classAndMethodTreeCache = MapsP.createLruCache(cacheSize);
      this.fromExpressionTreeCache = MapsP.createLruCache(cacheSize);
      this.fromMemberTreeCache = MapsP.createLruCache(cacheSize);
      this.fromTypeTreeCache = MapsP.createLruCache(cacheSize);
      this.elementCache = MapsP.createLruCache(cacheSize);
      this.elementToTreeCache = MapsP.createLruCache(cacheSize);
      this.annotationClassNames =
          Collections.synchronizedMap(MapsP.createLruCache(ANNOTATION_CACHE_SIZE));
    } else {
      this.classAndMethodTreeCache = null;
      this.fromExpressionTreeCache = null;
      this.fromMemberTreeCache = null;
      this.fromTypeTreeCache = null;
      this.elementCache = null;
      this.elementToTreeCache = null;
      this.annotationClassNames = null;
    }

    this.typeFormatter = createAnnotatedTypeFormatter();
    this.annotationFormatter = createAnnotationFormatter();
    this.typeInformationPresenter = createTypeInformationPresenter();

    if (!checker.hasOption("infer")) {
      wholeProgramInference = null;
    } else {
      checkInvalidOptionsInferSignatures();
      String inferArg = checker.getOption("infer");
      // No argument means "jaifs", for (temporary) backwards compatibility.
      if (inferArg == null) {
        inferArg = "jaifs";
      }
      switch (inferArg) {
        case "stubs" -> wpiOutputFormat = WholeProgramInference.OutputFormat.STUB;
        case "jaifs" -> wpiOutputFormat = WholeProgramInference.OutputFormat.JAIF;
        case "ajava" -> wpiOutputFormat = WholeProgramInference.OutputFormat.AJAVA;
        default ->
            throw new UserError(
                "Bad argument -Ainfer="
                    + inferArg
                    + " should be one of: -Ainfer=jaifs, -Ainfer=stubs, -Ainfer=ajava");
      }
      boolean showWpiFailedInferences = checker.hasOption("showWpiFailedInferences");
      String inferOutputDirectory =
          checker.getOption("inferOutputDirectory", "build/whole-program-inference");
      boolean inferOutputOriginal = checker.hasOption("inferOutputOriginal");
      if (inferOutputOriginal && wpiOutputFormat != WholeProgramInference.OutputFormat.AJAVA) {
        checker.message(
            Diagnostic.Kind.WARNING,
            "-AinferOutputOriginal only works with -Ainfer=ajava, so it is being ignored.");
      }
      if (wpiOutputFormat == WholeProgramInference.OutputFormat.AJAVA) {
        wholeProgramInference =
            new WholeProgramInferenceImplementation<>(
                this,
                new WholeProgramInferenceJavaParserStorage(
                    this, inferOutputDirectory, inferOutputOriginal),
                showWpiFailedInferences);
      } else {
        wholeProgramInference =
            new WholeProgramInferenceImplementation<>(
                this,
                new WholeProgramInferenceScenesStorage(this, inferOutputDirectory),
                showWpiFailedInferences);
      }
      if (!checker.hasOption("warns")) {
        // Without -Awarns, the inference output may be incomplete, because javac halts
        // after issuing an error.
        checker.message(Diagnostic.Kind.ERROR, "Do not supply -Ainfer without -Awarns");
      }
    }
    ignoreRawTypeArguments = checker.getBooleanOption("ignoreRawTypeArguments", true);

    objectGetClass = TreeUtils.getMethod("java.lang.Object", "getClass", 0, processingEnv);

    this.debugStubParser = checker.hasOption("stubDebug");

    annotatedForValueElement = TreeUtils.getMethod(AnnotatedFor.class, "value", 0, processingEnv);
    doesNotUnrefineReceiverValueElement =
        TreeUtils.getMethod(DoesNotUnrefineReceiver.class, "value", 0, processingEnv);
    ensuresQualifierExpressionElement =
        TreeUtils.getMethod(EnsuresQualifier.class, "expression", 0, processingEnv);
    ensuresQualifierListValueElement =
        TreeUtils.getMethod(EnsuresQualifier.List.class, "value", 0, processingEnv);
    ensuresQualifierIfExpressionElement =
        TreeUtils.getMethod(EnsuresQualifierIf.class, "expression", 0, processingEnv);
    ensuresQualifierIfResultElement =
        TreeUtils.getMethod(EnsuresQualifierIf.class, "result", 0, processingEnv);
    ensuresQualifierIfListValueElement =
        TreeUtils.getMethod(EnsuresQualifierIf.List.class, "value", 0, processingEnv);
    fieldInvariantFieldElement =
        TreeUtils.getMethod(FieldInvariant.class, "field", 0, processingEnv);
    fieldInvariantQualifierElement =
        TreeUtils.getMethod(FieldInvariant.class, "qualifier", 0, processingEnv);
    hasQualifierParameterValueElement =
        TreeUtils.getMethod(HasQualifierParameter.class, "value", 0, processingEnv);
    methodValClassNameElement = TreeUtils.getMethod(MethodVal.class, "className", 0, processingEnv);
    methodValMethodNameElement =
        TreeUtils.getMethod(MethodVal.class, "methodName", 0, processingEnv);
    methodValParamsElement = TreeUtils.getMethod(MethodVal.class, "params", 0, processingEnv);
    noQualifierParameterValueElement =
        TreeUtils.getMethod(NoQualifierParameter.class, "value", 0, processingEnv);
    requiresQualifierExpressionElement =
        TreeUtils.getMethod(RequiresQualifier.class, "expression", 0, processingEnv);
    requiresQualifierListValueElement =
        TreeUtils.getMethod(RequiresQualifier.List.class, "value", 0, processingEnv);
    sideEffectsOnlyValueElement =
        TreeUtils.getMethod(SideEffectsOnly.class, "value", 0, processingEnv);

    requiresQualifierTM =
        ElementUtils.getTypeElement(processingEnv, RequiresQualifier.class).asType();
    requiresQualifierListTM =
        ElementUtils.getTypeElement(processingEnv, RequiresQualifier.List.class).asType();
    ensuresQualifierTM =
        ElementUtils.getTypeElement(processingEnv, EnsuresQualifier.class).asType();
    ensuresQualifierListTM =
        ElementUtils.getTypeElement(processingEnv, EnsuresQualifier.List.class).asType();
    ensuresQualifierIfTM =
        ElementUtils.getTypeElement(processingEnv, EnsuresQualifierIf.class).asType();
    ensuresQualifierIfListTM =
        ElementUtils.getTypeElement(processingEnv, EnsuresQualifierIf.List.class).asType();

    mergeStubsWithSource = checker.hasOption("mergeStubsWithSource");
  }

  /**
   * Requires that supportedQuals is non-null and non-empty and each element is a type qualifier.
   * That is, no element has a {@code @Target} meta-annotation that contains something besides
   * TYPE_USE or TYPE_PARAMETER. ({@code @Target({})} is allowed.)
   *
   * @throws TypeSystemError if supportedQuals is empty or contains a non-type qualifier
   */
  private void checkSupportedQualsAreTypeQuals() {
    if (supportedQuals == null || supportedQuals.isEmpty()) {
      throw new TypeSystemError("Found no supported qualifiers.");
    }
    for (Class<? extends Annotation> annotationClass : supportedQuals) {
      // Check @Target values
      ElementType[] targetValues = annotationClass.getAnnotation(Target.class).value();
      List<ElementType> badTargetValues = new ArrayList<>(0);
      for (ElementType element : targetValues) {
        if (!(element == ElementType.TYPE_USE || element == ElementType.TYPE_PARAMETER)) {
          // if there's an ElementType with an enumerated value of something other
          // than TYPE_USE or TYPE_PARAMETER then it isn't a valid qualifier
          badTargetValues.add(element);
        }
      }
      if (!badTargetValues.isEmpty()) {
        String msg =
            "The @Target meta-annotation on type qualifier "
                + annotationClass.toString()
                + " must not contain "
                + StringsP.conjunction("or", badTargetValues)
                + ".";
        throw new TypeSystemError(msg);
      }
    }
  }

  /**
   * This method is called only when {@code -Ainfer} is passed as an option. It checks if another
   * option that should not occur simultaneously with the whole-program inference is also passed as
   * an argument, and aborts the process if that is the case. For example, the whole-program
   * inference process was not designed to work with conservative defaults.
   *
   * <p>Subclasses can override this method to add more options.
   */
  protected void checkInvalidOptionsInferSignatures() {
    // See Issue 683
    // https://github.com/typetools/checker-framework/issues/683
    if (checker.useConservativeDefault("source") || checker.useConservativeDefault("bytecode")) {
      throw new UserError(
          "The option -Ainfer=... cannot be used together with conservative defaults.");
    }
  }

  /**
   * Actions that logically belong in the constructor, but need to run after the subclass
   * constructor has completed. In particular, {@link AnnotationFileElementTypes#parseStubFiles()}
   * might try to do type resolution with this AnnotatedTypeFactory.
   */
  protected void postInit(
      @UnderInitialization(AnnotatedTypeFactory.class) AnnotatedTypeFactory this) {
    this.qualHierarchy = createQualifierHierarchy();
    if (qualHierarchy == null) {
      throw new TypeSystemError(
          "AnnotatedTypeFactory with null qualifier hierarchy not supported.");
    } else if (!qualHierarchy.isValid()) {
      throw new TypeSystemError(
          "AnnotatedTypeFactory: invalid qualifier hierarchy: %s %s ",
          qualHierarchy.getClass(), qualHierarchy);
    }
    this.typeHierarchy = createTypeHierarchy();
    this.typeVarSubstitutor = createTypeVariableSubstitutor();
    this.typeArgumentInference = createTypeArgumentInference();
    this.qualifierUpperBounds = createQualifierUpperBounds();

    // TODO: is this the best location for declaring this alias?
    addAliasedDeclAnnotation(
        org.jmlspecs.annotation.Pure.class,
        org.checkerframework.dataflow.qual.Pure.class,
        AnnotationBuilder.fromClass(elements, org.checkerframework.dataflow.qual.Pure.class));

    // Accommodate the inability to write @InheritedAnnotation on these annotations.
    addInheritedAnnotation(
        AnnotationBuilder.fromClass(elements, org.checkerframework.dataflow.qual.Pure.class));
    addInheritedAnnotation(
        AnnotationBuilder.fromClass(
            elements, org.checkerframework.dataflow.qual.SideEffectFree.class));
    // `@SideEffectsOnly` is not in `inheritedAnnotations`, even though it is inherited, because
    // inheriting it as an annotation would lose track of which method declared each of its
    // expressions.  `inheritOverriddenDeclAnnos` inherits it separately; see
    // `getSideEffectsOnlyExpressionMap`.
    addInheritedAnnotation(
        AnnotationBuilder.fromClass(
            elements, org.checkerframework.dataflow.qual.Deterministic.class));
    addInheritedAnnotation(
        AnnotationBuilder.fromClass(
            elements, org.checkerframework.dataflow.qual.TerminatesExecution.class));

    initializeReflectionResolution();

    if (this.getClass() == AnnotatedTypeFactory.class) {
      this.parseAnnotationFiles();
    }
    TypeMirror iterableTypeMirror =
        ElementUtils.getTypeElement(processingEnv, Iterable.class).asType();
    this.iterableDeclType =
        (AnnotatedDeclaredType) AnnotatedTypeMirror.createType(iterableTypeMirror, this, true);
  }

  /**
   * Returns the checker associated with this factory.
   *
   * @return the checker associated with this factory
   */
  public BaseTypeChecker getChecker() {
    return checker;
  }

  /**
   * Returns the names of the annotation processors that are being run.
   *
   * @return the names of the annotation processors that are being run
   */
  @SuppressWarnings("JdkObsolete") // ClassLoader.getResources returns an Enumeration
  public List<String> getCheckerNames() {
    com.sun.tools.javac.util.Context context =
        ((JavacProcessingEnvironment) processingEnv).getContext();
    String processorArg = Options.instance(context).get("-processor");
    if (processorArg != null) {
      return SystemUtil.commaSplitter.splitToList(processorArg);
    }
    try {
      String filename = "META-INF/services/javax.annotation.processing.Processor";
      List<String> result = new ArrayList<>();
      Enumeration<URL> urls = getClass().getClassLoader().getResources(filename);
      while (urls.hasMoreElements()) {
        URL url = urls.nextElement();
        try (BufferedReader in =
            new BufferedReader(new InputStreamReader(url.openStream(), StandardCharsets.UTF_8))) {
          result.addAll(in.lines().collect(Collectors.toList()));
        }
      }
      return result;
    } catch (IOException e) {
      throw new BugInCF(e);
    }
  }

  /**
   * Creates {@link QualifierUpperBounds} for this type factory.
   *
   * @return a new {@link QualifierUpperBounds} for this type factory
   */
  protected QualifierUpperBounds createQualifierUpperBounds() {
    return new QualifierUpperBounds(this);
  }

  /**
   * Returns {@link QualifierUpperBounds} for this type factory.
   *
   * @return {@link QualifierUpperBounds} for this type factory
   */
  public QualifierUpperBounds getQualifierUpperBounds() {
    return qualifierUpperBounds;
  }

  /**
   * Returns the WholeProgramInference instance (might be null).
   *
   * @return the WholeProgramInference instance, or null
   */
  public @Nullable WholeProgramInference getWholeProgramInference() {
    return wholeProgramInference;
  }

  /** Initializes reflection resolution. */
  protected void initializeReflectionResolution() {
    if (checker.shouldResolveReflection()) {
      boolean debug = "debug".equals(checker.getOption("resolveReflection"));

      MethodValChecker methodValChecker = checker.getSubchecker(MethodValChecker.class);
      assert methodValChecker != null
          : "AnnotatedTypeFactory: reflection resolution was requested,"
              + " but MethodValChecker isn't a subchecker.";
      MethodValAnnotatedTypeFactory methodValATF =
          (MethodValAnnotatedTypeFactory) methodValChecker.getAnnotationProvider();

      reflectionResolver = new DefaultReflectionResolver(checker, methodValATF, debug);
    }
  }

  /**
   * Sets the CompilationUnitTree that should be used.
   *
   * @param newRoot the new compilation unit to use
   */
  public void setRoot(@Nullable CompilationUnitTree newRoot) {
    if (newRoot != null && wholeProgramInference != null) {
      for (Tree typeDecl : newRoot.getTypeDecls()) {
        if (typeDecl.getKind() == Tree.Kind.CLASS) {
          ClassTree classTree = (ClassTree) typeDecl;
          wholeProgramInference.preprocessClassTree(classTree);
        }
      }
    }

    this.root = newRoot;
    // Do not clear here. Only the primary checker should clear this cache.
    // treePathCache.clear();

    // setRoot in a GenericAnnotatedTypeFactory will clear this;
    // if this isn't a GenericATF, then it must clear it itself.
    if (!(this instanceof GenericAnnotatedTypeFactory)) {
      artificialTreeToEnclosingElementMap.clear();
    }

    if (shouldCache) {
      // Clear the caches with trees because once the compilation unit changes,
      // the trees may be modified and lose type arguments.
      elementToTreeCache.clear();
      fromExpressionTreeCache.clear();
      fromMemberTreeCache.clear();
      fromTypeTreeCache.clear();
      classAndMethodTreeCache.clear();
      if (recordPatternTypeInferenceCache != null) {
        recordPatternTypeInferenceCache.clear();
      }

      // There is no need to clear the following cache, it is limited by cache size and it
      // contents won't change between compilation units.
      // elementCache.clear();
    }

    // Unlike elementCache, this is keyed by elements of the compilation unit being processed and
    // is unbounded, so it must be cleared whether or not caching is enabled.
    lambdaParamTypes.clear();
    // A TypeArgumentInference can cache results whether or not caching is enabled.
    typeArgumentInference.clearCache();

    // The previous compilation unit's ajava annotations do not apply to the new one.
    boolean hadCurrentFileAjavaTypes = currentFileAjavaTypes != null;
    currentFileAjavaTypes = null;

    if (newRoot != null && checker.hasOption("ajava")) {
      // Search for an ajava file with annotations for the current source file and the current
      // checker. It will be in a directory specified by the "ajava" option in a subdirectory
      // corresponding to this file's package. For example, a file in package a.b would be in
      // a subdirectory a/b. The filename is ClassName-checker.qualified.name.ajava. If such a
      // file exists, read its detailed annotation data, including annotations on private
      // elements.

      String packagePrefix =
          newRoot.getPackageName() != null
              ? TreeUtils.nameExpressionToString(newRoot.getPackageName()) + "."
              : "";

      // The method getName() returns a path.
      String rootFile = newRoot.getSourceFile().getName();
      String className = rootFile;
      // Extract the basename.
      int lastSeparator = className.lastIndexOf(File.separator);
      if (lastSeparator != -1) {
        className = className.substring(lastSeparator + 1);
      }
      // Drop the ".java" extension.
      if (className.endsWith(".java")) {
        className = className.substring(0, className.length() - ".java".length());
      }

      String qualifiedName = packagePrefix + className;

      // If the map contains exactly one element, the user supplied a specific .ajava file, with no
      // ambiguity, and this method parses it.
      Map<String, AnnotationFileResource> candidateAjavaFiles = candidateAjavaFiles(qualifiedName);
      if (candidateAjavaFiles.size() == 1) {
        AnnotationFileResource ajavaFile = candidateAjavaFiles.values().iterator().next();
        currentFileAjavaTypes = new AnnotationFileElementTypes(this);
        try {
          currentFileAjavaTypes.parseAjavaFileWithTree(ajavaFile, newRoot);
        } catch (Throwable e) {
          throw new Error(
              "Problem while parsing "
                  + ajavaFile.getDescription()
                  + " that corresponds to "
                  + rootFile,
              e);
        }
      } else if (candidateAjavaFiles.size() > 1) {
        checker.reportWarning(
            newRoot, "ambiguous.ajava", String.join(", ", candidateAjavaFiles.keySet()));
      }
    }

    // Cached types and declaration annotations may reflect the previous compilation unit's ajava
    // annotations, or may lack the new compilation unit's ajava annotations.
    if (hadCurrentFileAjavaTypes || currentFileAjavaTypes != null) {
      if (shouldCache) {
        elementCache.clear();
      }
      cacheDeclAnnos.clear();
      // Populated in lockstep with `cacheDeclAnnos`.
      inheritedSideEffectsOnlyExpressions.clear();
    }
  }

  /**
   * Returns the candidate ajava files for {@code qualifiedName} and the current checker, from the
   * locations in the "ajava" command-line option. Each location is a directory, an archive, or a
   * specific ajava file.
   *
   * @param qualifiedName the fully-qualified name that corresponds to a source file, such as {@code
   *     a.b.Foo} for a file {@code Foo.java} in package {@code a.b}
   * @return a map from the description of each candidate ajava file to that file. If the map
   *     contains more than one element, the correct ajava file is ambiguous.
   */
  private Map<String, AnnotationFileResource> candidateAjavaFiles(String qualifiedName) {
    Map<String, AnnotationFileResource> candidateAjavaFiles = new LinkedHashMap<>(1);
    // All .ajava files for this checker end in this string.
    String checkerAjavaEnding = "-" + checker.getClass().getCanonicalName() + ".ajava";
    // All .ajava files for this class + checker combo end in this string.
    String ajavaEnding = qualifiedName.replaceAll("\\.", "/") + checkerAjavaEnding;
    for (String ajavaOption : checker.getStringsOption("ajava", File.pathSeparator)) {
      File foundLocation = AnnotationFileUtil.findFileSystemLocation(ajavaOption);
      File ajavaLocationFile = (foundLocation == null) ? new File(ajavaOption) : foundLocation;
      String ajavaLocation = ajavaLocationFile.getPath();
      // ajavaLocation might be (1) a directory, (2) the name of a specific ajava file, or
      // (3) a jar or zip archive. This code must handle all three possible cases.
      // Case (1): ajavaPath is a directory
      String ajavaPath = ajavaLocation + File.separator + ajavaEnding;
      File ajavaFileInDir = new File(ajavaPath);
      if (ajavaFileInDir.exists()) {
        // There is a candidate ajava file in one of the root directories.
        // Use the real path, so that a directory named twice (say, as "dir" and "./dir")
        // yields one candidate rather than an ambiguity.
        AnnotationFileResource ajavaFile =
            new FileAnnotationFileResource(AnnotationFileUtil.realPath(ajavaFileInDir).toFile());
        candidateAjavaFiles.put(ajavaFile.getDescription(), ajavaFile);
      } else if (ajavaLocationFile.isFile()
          && AnnotationFileUtil.isArchive(ajavaLocationFile.getName())) {
        // Case (3): ajavaLocation is an archive, whose root is like a directory in case (1).
        // Use the real path, so that an archive named twice (say, as "a.zip" and "./a.zip")
        // yields one candidate rather than an ambiguity.
        // Entries are keyed by normalized name, so an entry such as "./p/Foo-Checker.ajava"
        // matches. If several entries have the same normalized name, all are candidates, so
        // setRoot reports the ambiguity rather than silently choosing one of them.
        List<AnnotationFileResource> entries =
            ajavaArchiveEntries
                .computeIfAbsent(
                    AnnotationFileUtil.realPath(ajavaLocationFile).toFile(),
                    archive -> {
                      try {
                        return AnnotationFileUtil.archiveEntries(archive, checkerAjavaEnding);
                      } catch (IOException e) {
                        // parseAjavaFiles() has already issued a warning that the archive
                        // cannot be read.
                        return Collections.emptyMap();
                      }
                    })
                .getOrDefault(ajavaEnding, Collections.emptyList());
        // An archive can contain several entries with the same name, and thus the same
        // description. Number the repeats so that each remains a distinct candidate. The
        // entries of an archive are cached, so an archive named twice yields the same keys.
        Map<String, Integer> occurrences = new HashMap<>();
        for (AnnotationFileResource entry : entries) {
          String description = entry.getDescription();
          int occurrence = occurrences.getOrDefault(description, 0) + 1;
          occurrences.put(description, occurrence);
          String key =
              occurrence == 1 ? description : description + " (occurrence " + occurrence + ")";
          candidateAjavaFiles.put(key, entry);
        }
      } else {
        // Check case (2): ajavaPath might be a specific .ajava file. The tricky thing
        // about this is that the "root" is not known, so the correct .ajava file might
        // be ambiguous. Consider the following: there are two ajava files:
        // ~/foo/foo/Bar-checker.ajava and ~/baz/foo/Bar-checker.ajava. Which is the
        // correct one for class foo.Bar? It depends on whether there is a foo.foo.Bar
        // or a baz.foo.Bar elsewhere in the project. For that reason, parsing using a
        // specific file is done only after all candidates have been found, and if there is
        // more than one candidate, setRoot parses no file for this class and issues a
        // warning instead.
        // The user can disambiguate by supplying a root directory, instead of specific
        // files.
        // ajavaEnding uses "/", but ajavaLocation uses the file system's separator.
        if (ajavaLocation.endsWith(File.separator + ajavaEnding.replace('/', File.separatorChar))) {
          // This is a candidate ajava file. If it is the only candidate, then it
          // might be unambiguous. If not, setRoot issues a warning. Use the real path, so
          // that a file named twice (say, as "p/Foo-Checker.ajava" and
          // "./p/Foo-Checker.ajava") yields one candidate rather than an ambiguity.
          AnnotationFileResource ajavaFile =
              new FileAnnotationFileResource(
                  AnnotationFileUtil.realPath(ajavaLocationFile).toFile());
          candidateAjavaFiles.put(ajavaFile.getDescription(), ajavaFile);
        }
      }
    }
    return candidateAjavaFiles;
  }

  @SideEffectFree
  @Override
  public String toString() {
    return getClass().getSimpleName() + "#" + uid;
  }

  /**
   * Returns the {@link QualifierHierarchy} to be used by this checker.
   *
   * <p>The implementation builds the type qualifier hierarchy for the {@link
   * #getSupportedTypeQualifiers()} using the meta-annotations found in them. The current
   * implementation returns an instance of {@code NoElementQualifierHierarchy}.
   *
   * <p>Subclasses must override this method if their qualifiers have elements; the method must
   * return an implementation of {@link QualifierHierarchy}, such as {@link
   * ElementQualifierHierarchy}.
   *
   * @return a QualifierHierarchy for this type system
   */
  protected QualifierHierarchy createQualifierHierarchy() {
    return new NoElementQualifierHierarchy(
        this.getSupportedTypeQualifiers(),
        elements,
        (GenericAnnotatedTypeFactory<?, ?, ?, ?>) this);
  }

  /**
   * Returns the type qualifier hierarchy graph to be used by this processor.
   *
   * @see #createQualifierHierarchy()
   * @return the {@link QualifierHierarchy} for this checker
   */
  public final QualifierHierarchy getQualifierHierarchy() {
    return qualHierarchy;
  }

  /**
   * Returns true if the given qualifier is one of the top annotations for the qualifier hierarchy.
   *
   * @param qualifier a type qualifier
   * @return true if the given qualifier is one of the top annotations for the qualifier hierarchy
   */
  public final boolean isTop(AnnotationMirror qualifier) {
    return qualHierarchy.isTop(qualifier);
  }

  /**
   * Creates the type hierarchy to be used by this factory.
   *
   * <p>Subclasses can override this method to specify new type-checking rules beyond the typical
   * Java subtyping rules.
   *
   * @return the type relations class to check type subtyping
   */
  protected TypeHierarchy createTypeHierarchy() {
    return new DefaultTypeHierarchy(
        checker,
        getQualifierHierarchy(),
        ignoreRawTypeArguments,
        checker.hasOption("invariantArrays"));
  }

  /**
   * Returns the type hierarchy.
   *
   * @return the type hierarchy
   */
  public final TypeHierarchy getTypeHierarchy() {
    return typeHierarchy;
  }

  /** TypeVariableSubstitutor provides a method to replace type parameters with their arguments. */
  protected TypeVariableSubstitutor createTypeVariableSubstitutor() {
    return new TypeVariableSubstitutor();
  }

  public TypeVariableSubstitutor getTypeVarSubstitutor() {
    return typeVarSubstitutor;
  }

  /**
   * Creates the object that infers type arguments.
   *
   * @return the object that infers type arguments
   */
  protected TypeArgumentInference createTypeArgumentInference() {
    // Do not call getCacheSize() unless caching is enabled:  -AatfCacheSize is ignored (and not
    // validated) if -AatfDoNotCache is provided.  If caching is disabled, the cache is not used.
    return shouldCache
        ? new DefaultTypeArgumentInference(getCacheSize())
        : new DefaultTypeArgumentInference();
  }

  public TypeArgumentInference getTypeArgumentInference() {
    return typeArgumentInference;
  }

  /**
   * Factory method to easily change what {@link AnnotationClassLoader} is created to load type
   * annotation classes. Subclasses can override this method and return a custom
   * AnnotationClassLoader subclass to customize loading logic.
   */
  protected AnnotationClassLoader createAnnotationClassLoader() {
    return new AnnotationClassLoader(checker);
  }

  /**
   * Returns a mutable set of annotation classes that are supported by a checker.
   *
   * <p>Subclasses can override this method to return a mutable set of their supported type
   * qualifiers through one of the 3 approaches shown below.
   *
   * <p>Subclasses should not call this method; they should call {@link #getSupportedTypeQualifiers}
   * instead.
   *
   * <p>By default, a checker supports all annotations located in a subdirectory called {@literal
   * qual} that's located in the same directory as the checker. Note that only annotations defined
   * with the {@code @Target({ElementType.TYPE_USE})} meta-annotation (and optionally with the
   * additional value of {@code ElementType.TYPE_PARAMETER}, but no other {@code ElementType}
   * values) are automatically considered as supported annotations.
   *
   * <p>To support a different set of annotations than those in the {@literal qual} subdirectory, or
   * that have other {@code ElementType} values, see examples below.
   *
   * <p>In total, there are 3 ways to indicate annotations that are supported by a checker:
   *
   * <ol>
   *   <li>Only support annotations located in a checker's {@literal qual} directory:
   *       <p>This is the default behavior. Simply place those annotations within the {@literal
   *       qual} directory.
   *   <li>Support annotations located in a checker's {@literal qual} directory and a list of other
   *       annotations:
   *       <p>Place those annotations within the {@literal qual} directory, and override {@link
   *       #createSupportedTypeQualifiers()} by calling {@link #getBundledTypeQualifiers(Class...)}
   *       with a varargs parameter list of the other annotations. Code example:
   *       <pre>
   * {@code @Override
   * protected Set<Class<? extends Annotation>> createSupportedTypeQualifiers() {
   *   return getBundledTypeQualifiers(
   *     // These annotations are in the Called Methods Checker, not the Resource Leak Checker.
   *     CalledMethods.class, CalledMethodsBottom.class, CalledMethodsPredicate.class);
   * } }
   * </pre>
   *   <li>Support only annotations that are explicitly listed. This is common when a single
   *       directory holds qualifiers for multiple qualifier hierarchies. Override {@link
   *       #createSupportedTypeQualifiers()} and return a mutable set of the supported annotations.
   *       Code example:
   *       <pre>
   * {@code @Override
   * protected Set<Class<? extends Annotation>> createSupportedTypeQualifiers() {
   *   return new HashSet<Class<? extends Annotation>>(
   *       Arrays.asList(A.class, B.class));
   * } }
   * </pre>
   *       The set of qualifiers returned by {@link #createSupportedTypeQualifiers()} must be a
   *       fresh, mutable set. The method {@link #getBundledTypeQualifiers(Class...)} must return a
   *       fresh, mutable set.
   * </ol>
   *
   * @return the type qualifiers supported by this processor, or an empty set if none
   */
  protected Set<Class<? extends Annotation>> createSupportedTypeQualifiers() {
    return getBundledTypeQualifiers();
  }

  /**
   * Loads, via reflection, all bundled qualifiers. A bundled qualifier is one that is shipped with
   * the Checker Framework, in the qual directory of a checker. Returns the bundled annotations and
   * the annotations passed as arguments.
   *
   * <p>This method can be called in the overridden versions of {@link
   * #createSupportedTypeQualifiers()} in each checker.
   *
   * @param explicitlyListedAnnotations a varargs array of explicitly listed annotation classes to
   *     be added to the returned set
   * @return a mutable set of the loaded and listed annotation classes
   */
  @SafeVarargs
  protected final Set<Class<? extends Annotation>> getBundledTypeQualifiers(
      Class<? extends Annotation>... explicitlyListedAnnotations) {
    return loadTypeAnnotationsFromQualDir(explicitlyListedAnnotations);
  }

  /**
   * Instantiates the AnnotationClassLoader and loads, by reflection, all bundled annotations --
   * those contained in the qual directory of a checker. Also includes the annotations passed as
   * arguments (e.g., ones found in a different directory than qual).
   *
   * <p>Only type qualifier annotations are loaded (as defined by {@link
   * AnnotationClassLoader#isTypeQualifierAnnotation}). Other annotation classes must be explicitly
   * listed even if they are in the same directory as the checker's qual directory.
   *
   * @param explicitlyListedAnnotations a set of explicitly listed annotation classes to be added to
   *     the returned set; for example, it is frequently used to add Bottom qualifiers
   * @return a set of annotation class instances
   */
  @SafeVarargs
  @SuppressWarnings("varargs")
  private final Set<Class<? extends Annotation>> loadTypeAnnotationsFromQualDir(
      Class<? extends Annotation>... explicitlyListedAnnotations) {
    if (loader != null) {
      loader.close();
    }
    loader = createAnnotationClassLoader();

    Set<Class<? extends Annotation>> annotations = loader.getBundledAnnotationClasses();

    // This works because this method (`loadTypeAnnotationsFromQualDir`) is called in `postInit()`,
    // but `addAliasedTypeAnnotation` is called before `postInit()`.
    annotations.removeIf(this::isAliasedTypeAnnotation);

    // Add in all explicitly listed qualifiers.
    if (explicitlyListedAnnotations != null) {
      annotations.addAll(Arrays.asList(explicitlyListedAnnotations));
    }

    return annotations;
  }

  /**
   * Creates the {@link AnnotatedTypeFormatter} used by this type factory and all {@link
   * AnnotatedTypeMirror}s it creates. The {@link AnnotatedTypeFormatter} is used in {@link
   * AnnotatedTypeMirror#toString()} and will affect the error messages printed for checkers that
   * use this type factory.
   *
   * @return the {@link AnnotatedTypeFormatter} to pass to all {@link AnnotatedTypeMirror}s
   */
  protected AnnotatedTypeFormatter createAnnotatedTypeFormatter() {
    boolean printVerboseGenerics = checker.hasOption("printVerboseGenerics");
    return new DefaultAnnotatedTypeFormatter(
        printVerboseGenerics,
        // -AprintVerboseGenerics implies -AprintAllQualifiers
        printVerboseGenerics || checker.hasOption("printAllQualifiers"));
  }

  /**
   * Returns the current {@link AnnotatedTypeFormatter}.
   *
   * @return the current {@link AnnotatedTypeFormatter}
   */
  public AnnotatedTypeFormatter getAnnotatedTypeFormatter() {
    return typeFormatter;
  }

  /**
   * Creates the {@link AnnotationFormatter} used by this type factory.
   *
   * @return the {@link AnnotationFormatter} used by this type factory
   */
  protected AnnotationFormatter createAnnotationFormatter() {
    return new DefaultAnnotationFormatter();
  }

  /**
   * Returns the current {@link AnnotationFormatter}.
   *
   * @return the current {@link AnnotationFormatter}
   */
  public AnnotationFormatter getAnnotationFormatter() {
    return annotationFormatter;
  }

  /**
   * Creates the {@link TypeInformationPresenter} used in {@link #postProcessClassTree(ClassTree)}
   * to output type information about the current class.
   *
   * @return the {@link TypeInformationPresenter} used by this type factory, or null
   */
  protected @Nullable TypeInformationPresenter createTypeInformationPresenter() {
    // TODO: look into a similar mechanism as for CFG visualization.
    if (checker.hasOption("lspTypeInfo")) {
      return new TypeInformationPresenter(this);
    } else {
      return null;
    }
  }

  /**
   * Returns an immutable set of the classes corresponding to the type qualifiers supported by this
   * checker.
   *
   * <p>Subclasses cannot override this method; they should override {@link
   * #createSupportedTypeQualifiers createSupportedTypeQualifiers} instead.
   *
   * @see #createSupportedTypeQualifiers()
   * @return an immutable set of the supported type qualifiers, or an empty set if no qualifiers are
   *     supported
   */
  public final Set<Class<? extends Annotation>> getSupportedTypeQualifiers() {
    if (this.supportedQuals == null) {
      supportedQuals = createSupportedTypeQualifiers();
      checkSupportedQualsAreTypeQuals();
    }
    return supportedQuals;
  }

  /**
   * Returns an immutable set of the fully qualified names of the type qualifiers supported by this
   * checker.
   *
   * <p>Subclasses cannot override this method; they should override {@link
   * #createSupportedTypeQualifiers createSupportedTypeQualifiers} instead.
   *
   * @see #createSupportedTypeQualifiers()
   * @return an immutable set of the supported type qualifiers, or an empty set if no qualifiers are
   *     supported
   */
  public final Set<@CanonicalName String> getSupportedTypeQualifierNames() {
    if (this.supportedQualNames == null) {
      supportedQualNames = new HashSet<>();
      for (Class<?> clazz : getSupportedTypeQualifiers()) {
        supportedQualNames.add(clazz.getCanonicalName());
      }
      supportedQualNames = Collections.unmodifiableSet(supportedQualNames);
    }
    return supportedQualNames;
  }

  // **********************************************************************
  // Factories for annotated types that account for default qualifiers
  // **********************************************************************

  /**
   * Returns the size for LRU caches. It is either the value supplied via the {@code -AatfCacheSize}
   * option or the default cache size.
   *
   * @return cache size passed as argument to checker or DEFAULT_CACHE_SIZE
   */
  protected int getCacheSize() {
    String option = checker.getOption("atfCacheSize");
    if (option == null) {
      return DEFAULT_CACHE_SIZE;
    }
    try {
      int parsed = Integer.parseInt(option);
      if (parsed <= 0) {
        throw new UserError("atfCacheSize must be a positive integer: " + option);
      }
      return parsed;
    } catch (NumberFormatException ex) {
      throw new UserError("atfCacheSize must be a positive integer: " + option);
    }
  }

  /**
   * Returns an AnnotatedTypeMirror representing the annotated type of {@code elt}.
   *
   * @param elt the element
   * @return the annotated type of {@code elt}
   */
  public AnnotatedTypeMirror getAnnotatedType(Element elt) {
    if (elt == null) {
      throw new BugInCF("AnnotatedTypeFactory.getAnnotatedType: null element");
    }
    // Annotations explicitly written in the source code,
    // or obtained from bytecode.
    AnnotatedTypeMirror type = fromElement(elt);
    addComputedTypeAnnotations(elt, type);
    return type;
  }

  /**
   * Returns an AnnotatedTypeMirror representing the annotated type of {@code clazz}.
   *
   * @param clazz a class
   * @return the annotated type of {@code clazz}
   */
  public AnnotatedTypeMirror getAnnotatedType(Class<?> clazz) {
    return getAnnotatedType(elements.getTypeElement(clazz.getCanonicalName()));
  }

  @Override
  public @Nullable AnnotationMirror getAnnotationMirror(
      Tree tree, Class<? extends Annotation> target) {
    if (isSupportedQualifier(target)) {
      AnnotatedTypeMirror atm = getAnnotatedType(tree);
      return atm.getPrimaryAnnotation(target);
    }
    return null;
  }

  /**
   * Returns an AnnotatedTypeMirror representing the annotated type of {@code tree}.
   *
   * @param tree the AST node
   * @return the annotated type of {@code tree}
   */
  public AnnotatedTypeMirror getAnnotatedType(Tree tree) {
    if (debugGat) {
      logGat("getAnnotatedType(%s)%n", tree);
    }

    if (tree == null) {
      throw new BugInCF("AnnotatedTypeFactory.getAnnotatedType: null tree");
    }
    if (shouldCache && classAndMethodTreeCache.containsKey(tree)) {
      return classAndMethodTreeCache.get(tree).deepCopy();
    }

    AnnotatedTypeMirror type;
    if (TreeUtils.isClassTree(tree)) {
      type = fromClass((ClassTree) tree);
    } else if (tree instanceof MethodTree || tree instanceof VariableTree) {
      type = fromMember(tree);
    } else if (TreeUtils.isExpressionTree(tree)) {
      tree = TreeUtils.withoutParens((ExpressionTree) tree);
      type = fromExpression((ExpressionTree) tree);
      if (debugGat) {
        logGat("getAnnotatedType(%s): fromExpression=>%s%n", tree, type);
      }
    } else {
      throw new BugInCF(
          "AnnotatedTypeFactory.getAnnotatedType: query of annotated type for tree "
              + tree.getKind());
    }

    if (debugGat) {
      logGat("getAnnotatedType(%s): before addComputedTypeAnnotations, type=%s%n", tree, type);
    }
    addComputedTypeAnnotations(tree, type);
    if (tree instanceof TypeCastTree) {
      type = applyCaptureConversion(type);
    }
    if (debugGat) {
      logGat("getAnnotatedType(%s): after addComputedTypeAnnotations, type=%s%n", tree, type);
    }

    if (TreeUtils.isClassTree(tree) || tree instanceof MethodTree) {
      // Don't cache VARIABLE
      if (shouldCache) {
        classAndMethodTreeCache.put(tree, type.deepCopy());
      }
    } else {
      // No caching otherwise
    }

    return type;
  }

  /**
   * Called by {@link BaseTypeVisitor#visitClass(ClassTree, Void)} before the classTree is type
   * checked.
   *
   * @param classTree the class on which to perform preprocessing
   */
  public void preProcessClassTree(ClassTree classTree) {}

  /**
   * Called by {@link BaseTypeVisitor#visitClass(ClassTree, Void)} after the ClassTree has been type
   * checked.
   *
   * <p>The default implementation uses this to store the defaulted AnnotatedTypeMirrors and
   * inherited declaration annotations back into the corresponding Elements. Subclasses might want
   * to override this method if storing defaulted types is not desirable.
   *
   * @param tree the class to postprocess
   */
  public void postProcessClassTree(ClassTree tree) {
    TypesIntoElements.store(processingEnv, this, tree);
    DeclarationsIntoElements.store(processingEnv, this, tree);

    if (typeInformationPresenter != null) {
      typeInformationPresenter.process(tree);
    }

    if (wholeProgramInference != null) {
      // Write out the results of whole-program inference, just once for each class.  As soon
      // as any class is finished processing, all modified scenes are written to files, in
      // case this was the last class to be processed.  Post-processing of subsequent classes
      // might result in re-writing some of the scenes if new information has been written to
      // them.
      wholeProgramInference.writeResultsToFile(wpiOutputFormat, this.checker);
    }
  }

  /**
   * Determines the annotated type from a type in tree form.
   *
   * <p>Note that we cannot decide from a Tree whether it is a type use or an expression.
   * TreeUtils.isTypeTree is only an under-approximation. For example, an identifier can be either a
   * type or an expression.
   *
   * @param tree the type tree
   * @return the annotated type of the type in the AST
   */
  public AnnotatedTypeMirror getAnnotatedTypeFromTypeTree(Tree tree) {
    if (tree == null) {
      throw new BugInCF("AnnotatedTypeFactory.getAnnotatedTypeFromTypeTree: null tree");
    }
    AnnotatedTypeMirror type = fromTypeTree(tree);
    addComputedTypeAnnotations(tree, type);
    return type;
  }

  /**
   * Returns the qualifiers to which an instanceof refines its expression. Each is a qualifier that
   * is explicitly written on the reference type (the type after "instanceof") and that is strictly
   * more specific than the expression's effective qualifier in the same hierarchy. For a binding
   * pattern, the reference type is the declared type of the binding variable, as in {@code e
   * instanceof @A T v}.
   *
   * <p>Defaulted qualifiers of the reference type play no role, so a qualifier written in one
   * hierarchy refines the expression even if the reference type is not a subtype of the
   * expression's type in another hierarchy.
   *
   * @param tree an instanceof tree
   * @param expType the type of the expression that {@code tree} tests
   * @return the qualifiers to which {@code tree} refines its expression where it is true
   */
  public AnnotationMirrorSet getInstanceOfRefinement(
      InstanceOfTree tree, AnnotatedTypeMirror expType) {
    // The reference type, with only its explicitly-written qualifiers.
    AnnotatedTypeMirror refType;
    Tree patternTree = tree.getPattern();
    if (patternTree == null) {
      refType = fromTypeTree(tree.getType());
    } else if (patternTree instanceof BindingPatternTree bindingPatternTree) {
      refType = fromMember(bindingPatternTree.getVariable());
    } else {
      // TODO: Refine the expression by an annotated deconstruction pattern.
      return AnnotationMirrorSet.emptySet();
    }

    AnnotationMirrorSet result = new AnnotationMirrorSet();
    for (AnnotationMirror refAnno : refType.getPrimaryAnnotations()) {
      // Use the effective qualifier, so that an expression whose type is a type variable or
      // wildcard without a primary qualifier is compared via its upper bound.
      AnnotationMirror expAnno = expType.getAnnotationInHierarchy(refAnno);
      if (expAnno != null
          && !AnnotationUtils.areSame(refAnno, expAnno)
          && qualHierarchy.isSubtypeShallow(
              refAnno, refType.getUnderlyingType(), expAnno, expType.getUnderlyingType())) {
        result.add(refAnno);
      }
    }
    return result;
  }

  /**
   * Returns the qualifiers to which a type pattern refines its binding variable {@code varTree},
   * such as {@code v} in {@code e instanceof T v}, where the pattern matches a value of type {@code
   * matchedType}. The binding variable is treated as if it were assigned a cast of the value to its
   * declared type, such as {@code T v = (T) e;}. So, for each effective qualifier of {@code
   * matchedType}, the result contains that qualifier if it is a subtype of the qualifier of the
   * variable's declared type in the same hierarchy (or if the declared type has no primary
   * qualifier in that hierarchy), and otherwise contains the declared qualifier.
   *
   * @param varTree the binding variable of a type pattern
   * @param matchedType the type of the value that the type pattern matches
   * @return the qualifiers to which the type pattern refines {@code varTree} where it matches
   */
  public AnnotationMirrorSet getBindingVariableRefinement(
      VariableTree varTree, AnnotatedTypeMirror matchedType) {
    // The declared type includes defaults, because a type pattern, like a cast, checks the
    // matched value against the defaulted type; see BaseTypeVisitor.checkInstanceofSafety.
    AnnotatedTypeMirror declaredType = getAnnotatedType(varTree);
    AnnotationMirrorSet result = new AnnotationMirrorSet();
    // Use the effective qualifiers, so that a value whose type is a type variable or wildcard
    // without a primary qualifier refines the binding variable by its upper bound.
    for (AnnotationMirror matchedAnno : matchedType.getAnnotations()) {
      AnnotationMirror declaredAnno = declaredType.getPrimaryAnnotationInHierarchy(matchedAnno);
      if (declaredAnno == null
          || qualHierarchy.isSubtypeShallow(
              matchedAnno,
              matchedType.getUnderlyingType(),
              declaredAnno,
              declaredType.getUnderlyingType())) {
        result.add(matchedAnno);
      } else {
        // Like the result of a cast, use the declared qualifier, even if it is incomparable to
        // the matched value's qualifier.  The greatest lower bound would be wrong:  if the two
        // are incomparable, it is bottom, which makes every use of the variable type-check.
        result.add(declaredAnno);
      }
    }
    return result;
  }

  /**
   * Returns the set of qualifiers that are the upper bounds for a use of the type. The result
   * contains exactly one qualifier in each type hierarchy. An overriding method must also return
   * exactly one qualifier in each type hierarchy.
   *
   * @param type a type whose upper bounds to obtain
   * @return the set of qualifiers that are the upper bounds for a use of the type
   */
  public AnnotationMirrorSet getTypeDeclarationBounds(TypeMirror type) {
    return qualifierUpperBounds.getBoundQualifiers(type);
  }

  /**
   * Returns the set of qualifiers that are the upper bound for a type use if no other bound is
   * specified for the type.
   *
   * <p>This implementation returns the top qualifiers by default. Subclasses can override this
   * method to return different qualifiers. The result need not contain a qualifier in every type
   * hierarchy; in a hierarchy in which it has none, the default upper bound is top.
   *
   * @return the set of qualifiers that are the upper bound for a type use if no other bound is
   *     specified for the type
   */
  protected AnnotationMirrorSet getDefaultTypeDeclarationBounds() {
    return qualHierarchy.getTopAnnotations();
  }

  /**
   * Returns the type of the extends or implements clause.
   *
   * <p>The primary qualifier is either an explicit annotation on {@code clause}, or it is the
   * qualifier upper bounds for uses of the type of the clause.
   *
   * @param clause tree that represents an extends or implements clause
   * @return the type of the extends or implements clause
   */
  public AnnotatedTypeMirror getTypeOfExtendsImplements(Tree clause) {
    AnnotatedTypeMirror fromTypeTree = fromTypeTree(clause);
    AnnotationMirrorSet bound = getTypeDeclarationBounds(fromTypeTree.getUnderlyingType());
    fromTypeTree.addMissingAnnotations(bound);
    // Annotate any type variables in the type.
    addComputedTypeAnnotations(clause, fromTypeTree);
    return fromTypeTree;
  }

  // **********************************************************************
  // Factories for annotated types that do not account for default qualifiers.
  // They only include qualifiers explicitly inserted by the user.
  // **********************************************************************

  /**
   * Creates an AnnotatedTypeMirror for {@code elt} that includes: annotations explicitly written on
   * the element and annotations from stub files.
   *
   * <p>Does not include default qualifiers. To obtain them, use {@link #getAnnotatedType(Element)}.
   *
   * <p>Does not include fake overrides from the stub file.
   *
   * @param elt the element
   * @return AnnotatedTypeMirror of the element with explicitly-written and stub file annotations
   */
  public AnnotatedTypeMirror fromElement(Element elt) {
    if (shouldCache && elementCache.containsKey(elt)) {
      return elementCache.get(elt).deepCopy();
    }
    if (elt.getKind() == ElementKind.PACKAGE) {
      return toAnnotatedType(elt.asType(), false);
    }
    AnnotatedTypeMirror type;

    // Because of a bug in Java 8, annotations on type parameters are not stored in elements, so
    // get explicit annotations from the tree. (This bug has been fixed in Java 9.)  Also, since
    // annotations computed by the AnnotatedTypeFactory are stored in the element, the
    // annotations have to be retrieved from the tree so that only explicit annotations are
    // returned.
    Tree decl = declarationFromElement(elt);

    if (decl == null) {
      type = stubTypes.getAnnotatedTypeMirror(elt);
      if (type == null) {
        type = toAnnotatedType(elt.asType(), ElementUtils.isTypeDeclaration(elt));
        ElementAnnotationApplier.apply(type, elt, this);
      }
    } else if (decl instanceof ClassTree ct) {
      type = fromClass(ct);
    } else if (decl instanceof VariableTree) {
      type = fromMember(decl);
    } else if (decl instanceof MethodTree) {
      type = fromMember(decl);
    } else if (decl instanceof TypeParameterTree) {
      type = fromTypeTree(decl);
    } else {
      throw new BugInCF(
          "AnnotatedTypeFactory.fromElement: cannot be here. decl: "
              + decl.getKind()
              + " elt: "
              + elt);
    }

    type = mergeAnnotationFileAnnosIntoType(type, elt, ajavaTypes);
    if (currentFileAjavaTypes != null) {
      type = mergeAnnotationFileAnnosIntoType(type, elt, currentFileAjavaTypes);
    }

    if (mergeStubsWithSource) {
      if (debugStubParser) {
        System.out.printf("fromElement: mergeStubsIntoType(%s, %s)", type, elt);
      }
      type = mergeAnnotationFileAnnosIntoType(type, elt, stubTypes);
      if (debugStubParser) {
        System.out.printf(" => %s%n", type);
      }
    }
    // Caching is disabled if annotation files are being parsed, because calls to this
    // method before the annotation files are fully read can return incorrect results.
    if (shouldCache && !isParsingAnnotationFiles()) {
      elementCache.put(elt, type.deepCopy());
    }
    return type;
  }

  /**
   * Records the type that type argument inference determined for the implicitly typed lambda
   * parameter {@code param}, so that a later request for the parameter's type is answered from this
   * record instead of re-deriving the lambda's target type.
   *
   * <p>Call this only with a type from a completed inference; see {@link #lambdaParamTypes}.
   *
   * <p>This method has two other effects. If {@code type} is not the same as the previously
   * recorded type of {@code param} (or there is none), this method clears the type argument
   * inference cache (see {@link TypeArgumentInference#clearCache}). If caching was enabled when
   * this factory was constructed, this method discards the cached types of {@code param}, of its
   * declaration, and of every expression in the lambda's body.
   *
   * @param param an implicitly typed lambda parameter
   * @param type the type that inference determined for {@code param}
   */
  public void recordLambdaParameterType(VariableElement param, AnnotatedTypeMirror type) {
    AnnotatedTypeMirror oldType = lambdaParamTypes.put(param, type.deepCopy());
    // A cached inference result may have been computed from the old type of the parameter, for
    // example the result for `id(x)` in `x -> id(x)`.  The inference cache does not record which
    // lambda parameters each result depends on, so discard all of its results.  The inference
    // implementation may keep a cache even when this factory's caches are disabled, so notify it
    // regardless of whether they are.
    if (oldType == null || !lambdaParamTypeComparer.visit(type, oldType, null)) {
      typeArgumentInference.clearCache();
    }
    // The caches are null only if caching was disabled at construction.  Do not test shouldCache,
    // which a method such as getAnnotatedTypeLhs sets to false temporarily:  a cached type that
    // this method does not discard would be read once shouldCache is restored.
    if (elementCache != null) {
      // A request made before inference finished may have cached a type computed from a target
      // type that was not yet known, or from a different inference problem whose outermost tree is
      // the same (see DefaultTypeArgumentInference), or, during inference, a type that does not
      // account for the other function types of the lambda (see TypeFromMemberVisitor).  Both the
      // element's type and the type of its declaration are cached, and fromMember consults the
      // latter before reading lambdaParamTypes.  The type of each expression in the lambda's body
      // is cached, too, and it might have been computed from the parameter's type.
      elementCache.remove(param);
      Tree paramDecl = declarationFromElement(param);
      if (paramDecl != null) {
        fromMemberTreeCache.remove(paramDecl);
        TreePath paramPath = getPath(paramDecl);
        if (paramPath != null
            && paramPath.getParentPath().getLeaf() instanceof LambdaExpressionTree lambda) {
          new TreeScanner<Void, Void>() {
            @Override
            public Void scan(Tree tree, Void p) {
              fromExpressionTreeCache.remove(tree);
              return super.scan(tree, p);
            }
          }.scan(lambda.getBody(), null);
        }
      }
    }
  }

  /**
   * Returns the type that type argument inference determined for the implicitly typed lambda
   * parameter {@code param}, or null if no inference has determined it.
   *
   * @param param an element that might be an implicitly typed lambda parameter
   * @return the recorded type of {@code param}, or null if there is none
   */
  public @Nullable AnnotatedTypeMirror getRecordedLambdaParameterType(VariableElement param) {
    AnnotatedTypeMirror type = lambdaParamTypes.get(param);
    return type == null ? null : type.deepCopy();
  }

  /**
   * Returns an AnnotatedDeclaredType with explicit annotations from the ClassTree {@code tree}.
   *
   * @param tree the class declaration
   * @return AnnotatedDeclaredType with explicit annotations from {@code tree}
   */
  private AnnotatedDeclaredType fromClass(ClassTree tree) {
    return TypeFromTree.fromClassTree(this, tree);
  }

  /**
   * Creates an AnnotatedTypeMirror for a variable or method declaration tree. The
   * AnnotatedTypeMirror contains annotations explicitly written on the tree, and possibly others as
   * described below.
   *
   * <p>If a VariableTree is a parameter to a lambda, this method also adds annotations from the
   * declared type of the functional interface and the executable type of its method.
   *
   * <p>The returned AnnotatedTypeMirror also contains explicitly written annotations from any ajava
   * file and if {@code -AmergeStubsWithSource} is passed, it also merges any explicitly written
   * annotations from stub files. An exception: while the parser reads an annotation file, the
   * result lacks that file's annotations, and this method does not cache the result.
   *
   * @param tree a {@link MethodTree} or {@link VariableTree}
   * @return AnnotatedTypeMirror with explicit annotations from {@code tree}
   */
  private AnnotatedTypeMirror fromMember(Tree tree) {
    if (!(tree instanceof MethodTree || tree instanceof VariableTree)) {
      throw new BugInCF(
          "AnnotatedTypeFactory.fromMember: not a method or variable declaration: " + tree);
    }
    if (shouldCache && fromMemberTreeCache.containsKey(tree)) {
      return fromMemberTreeCache.get(tree).deepCopy();
    }
    AnnotatedTypeMirror result = TypeFromTree.fromMember(this, tree);

    result = mergeAnnotationFileAnnosIntoType(result, tree, ajavaTypes);
    if (currentFileAjavaTypes != null) {
      result = mergeAnnotationFileAnnosIntoType(result, tree, currentFileAjavaTypes);
    }

    if (mergeStubsWithSource) {
      if (debugStubParser) {
        System.out.printf("fromClass: mergeStubsIntoType(%s, %s)", result, tree);
      }
      result = mergeAnnotationFileAnnosIntoType(result, tree, stubTypes);
      if (debugStubParser) {
        System.out.printf(" => %s%n", result);
      }
    }

    // While the parser reads an annotation file, that file's AnnotationFileElementTypes returns no
    // annotations, so the result lacks that file's annotations for this member.
    if (shouldCache && !isParsingAnnotationFiles()) {
      fromMemberTreeCache.put(tree, result.deepCopy());
    }

    return result;
  }

  /**
   * Merges types from annotation files for {@code tree} into {@code type} by taking the greatest
   * lower bound of the annotations in both.
   *
   * @param type the type to apply annotation file types to
   * @param tree the tree from which to read annotation file types
   * @param source storage for current annotation file annotations
   * @return the given type, side-effected to add the annotation file types
   */
  private AnnotatedTypeMirror mergeAnnotationFileAnnosIntoType(
      @Nullable AnnotatedTypeMirror type, Tree tree, AnnotationFileElementTypes source) {
    Element elt = TreeUtils.elementFromTree(tree);
    return mergeAnnotationFileAnnosIntoType(type, elt, source);
  }

  /**
   * A scanner used to combine annotations from two AnnotatedTypeMirrors. The scanner requires
   * {@link #qualHierarchy}, which is set in {@link #postInit()} rather than the constructor, so
   * lazily initialize this field before use.
   */
  private @MonotonicNonNull AnnotatedTypeCombiner annotatedTypeCombiner = null;

  /**
   * Merges types from annotation files for {@code elt} into {@code type} by taking the greatest
   * lower bound of the annotations in both.
   *
   * @param type the type to apply annotation file types to
   * @param elt the element from which to read annotation file types
   * @param source storage for current annotation file annotations
   * @return the type, side-effected to add the annotation file types
   */
  protected AnnotatedTypeMirror mergeAnnotationFileAnnosIntoType(
      @Nullable AnnotatedTypeMirror type, Element elt, AnnotationFileElementTypes source) {
    AnnotatedTypeMirror typeFromFile = source.getAnnotatedTypeMirror(elt);
    if (typeFromFile == null) {
      return type;
    }
    if (type == null) {
      return typeFromFile;
    }
    if (annotatedTypeCombiner == null) {
      annotatedTypeCombiner = new AnnotatedTypeCombiner(qualHierarchy);
    }
    // Must merge (rather than only take the annotation file type if it is a subtype) to support
    // WPI.
    annotatedTypeCombiner.visit(typeFromFile, type);
    return type;
  }

  /**
   * Creates an AnnotatedTypeMirror for an ExpressionTree. The AnnotatedTypeMirror contains explicit
   * annotations written on the expression and for some expressions, annotations from
   * sub-expressions that could have been explicitly written, defaulted, refined, or otherwise
   * computed. (Expressions whose type includes annotations from sub-expressions are:
   * ArrayAccessTree, ConditionalExpressionTree, IdentifierTree, MemberSelectTree, and
   * MethodInvocationTree.)
   *
   * <p>For example, the AnnotatedTypeMirror returned for an array access expression is the fully
   * annotated type of the array component of the array being accessed.
   *
   * @param tree an expression
   * @return AnnotatedTypeMirror of the expression, either fully annotated or partially annotated
   *     depending on the kind of expression
   * @see TypeFromExpressionVisitor
   */
  private AnnotatedTypeMirror fromExpression(ExpressionTree tree) {
    if (debugGat) {
      logGat("fromExpression(%s) of kind %s%n", tree, tree.getKind());
    }
    if (shouldCache && fromExpressionTreeCache.containsKey(tree)) {
      if (debugGat) {
        logGat("fromExpression(%s) => [cached] %s%n", tree, fromExpressionTreeCache.get(tree));
      }
      return fromExpressionTreeCache.get(tree).deepCopy();
    }

    AnnotatedTypeMirror result = TypeFromTree.fromExpression(this, tree);

    if (shouldCache
        // Don't cache the type of some expressions, because incorrect annotations would be
        // cached during dataflow analysis. See Issue #602.
        && !(tree instanceof NewClassTree)
        && !(tree instanceof NewArrayTree)
        && !(tree instanceof ConditionalExpressionTree)) {
      fromExpressionTreeCache.put(tree, result.deepCopy());
    }
    if (debugGat) {
      logGat("fromExpression(%s) => %s%n", tree, result);
    }
    return result;
  }

  /**
   * Creates an AnnotatedTypeMirror for the tree. The AnnotatedTypeMirror contains annotations
   * explicitly written on the tree. It also adds type arguments to raw types that include
   * annotations from the element declaration of the type {@link #fromElement(Element)}.
   *
   * <p>Called on the following trees: AnnotatedTypeTree, ArrayTypeTree, ParameterizedTypeTree,
   * PrimitiveTypeTree, TypeParameterTree, WildcardTree, UnionType, IntersectionTypeTree,
   * IdentifierTree, and MemberSelectTree.
   *
   * @param tree the type tree
   * @return the (partially) annotated type of the type in the AST
   */
  /*package-private*/ final AnnotatedTypeMirror fromTypeTree(Tree tree) {
    if (shouldCache && fromTypeTreeCache.containsKey(tree)) {
      return fromTypeTreeCache.get(tree).deepCopy();
    }

    AnnotatedTypeMirror result = TypeFromTree.fromTypeTree(this, tree);

    if (shouldCache) {
      fromTypeTreeCache.put(tree, result.deepCopy());
    }
    return result;
  }

  // **********************************************************************
  // Customization methods meant to be overridden by subclasses to include
  // defaulted annotations
  // **********************************************************************

  /**
   * Changes annotations on a type obtained from a {@link Tree}. By default, this method does
   * nothing. GenericAnnotatedTypeFactory uses this method to implement defaulting and inference
   * (flow-sensitive type refinement). Its subclasses usually override it only to customize default
   * annotations.
   *
   * <p>Subclasses that override this method should also override {@link
   * #addComputedTypeAnnotations(Element, AnnotatedTypeMirror)}.
   *
   * <p>In classes that extend {@link GenericAnnotatedTypeFactory}, override {@link
   * GenericAnnotatedTypeFactory#addComputedTypeAnnotations(Tree, AnnotatedTypeMirror, boolean)}
   * instead of this method.
   *
   * @param tree an AST node
   * @param type the type obtained from {@code tree}
   */
  protected void addComputedTypeAnnotations(Tree tree, AnnotatedTypeMirror type) {
    // Pass.
  }

  /**
   * Changes annotations on a type obtained from an {@link Element}. By default, this method does
   * nothing. GenericAnnotatedTypeFactory uses this method to implement defaulting.
   *
   * <p>Subclasses that override this method should also override {@link
   * #addComputedTypeAnnotations(Tree, AnnotatedTypeMirror)}.
   *
   * @param elt an element
   * @param type the type obtained from {@code elt}
   */
  public void addComputedTypeAnnotations(Element elt, AnnotatedTypeMirror type) {
    // Pass.
  }

  /**
   * Adds default annotations to {@code type}. This method should only be used in places where the
   * correct annotations cannot be computed because of type arguments of raw types. (See {@link
   * AnnotatedWildcardType#isTypeArgOfRawType()}.)
   *
   * @param type annotated type to which default annotations are added
   */
  public void addDefaultAnnotations(AnnotatedTypeMirror type) {
    // Pass.
  }

  /**
   * A callback method for the AnnotatedTypeFactory subtypes to customize directSupertypes().
   * Overriding methods should merely change the annotations on the supertypes, without adding or
   * removing new types.
   *
   * <p>The default implementation copies the annotations of {@code type} to each supertype, so that
   * {@code type} and its supertypes have the same qualifiers. It does not change the boxed
   * supertype of a primitive type, whose annotations {@link #getBoxedType} computes.
   *
   * @param type the type whose supertypes are desired
   * @param supertypes the supertypes as specified by the base AnnotatedTypeFactory
   */
  protected void postDirectSuperTypes(
      AnnotatedTypeMirror type, List<? extends AnnotatedTypeMirror> supertypes) {
    // Use the effective annotations here to get the correct annotations
    // for type variables and wildcards.
    AnnotationMirrorSet annotations = type.getAnnotations();
    boolean isPrimitive = type.getKind().isPrimitive();
    for (AnnotatedTypeMirror supertype : supertypes) {
      if (isPrimitive && supertype.getKind() == TypeKind.DECLARED) {
        // The boxed type, whose annotations getBoxedType() computes.
        continue;
      }
      if (!annotations.equals(supertype.getAnnotations())) {
        supertype.clearPrimaryAnnotations();
        // TODO: is this correct for type variables and wildcards?
        supertype.addAnnotations(annotations);
      }
    }
  }

  /**
   * A callback method for the AnnotatedTypeFactory subtypes to customize
   * AnnotatedTypes.asMemberOf(). Overriding methods should merely change the annotations on the
   * subtypes, without changing the types.
   *
   * @param type the annotated type of the element
   * @param owner the annotated type of the receiver of the accessing tree
   * @param element the element of the field or method
   */
  public void postAsMemberOf(AnnotatedTypeMirror type, AnnotatedTypeMirror owner, Element element) {
    if (element.getKind() == ElementKind.FIELD) {
      addAnnotationFromFieldInvariant(type, owner, (VariableElement) element);
    }
    addComputedTypeAnnotations(element, type);
  }

  /**
   * Adds the qualifier specified by a field invariant for {@code field} to {@code type}.
   *
   * @param type annotated type to which the annotation is added
   * @param accessedVia the annotated type of the receiver of the accessing tree. (Only used to get
   *     the type element of the underlying type.)
   * @param field element representing the field
   */
  protected void addAnnotationFromFieldInvariant(
      AnnotatedTypeMirror type, AnnotatedTypeMirror accessedVia, VariableElement field) {
    TypeMirror declaringType = accessedVia.getUnderlyingType();
    // Find the first upper bound that isn't a wildcard or type variable
    while (declaringType.getKind() == TypeKind.WILDCARD
        || declaringType.getKind() == TypeKind.TYPEVAR) {
      if (declaringType.getKind() == TypeKind.WILDCARD) {
        declaringType = TypesUtils.wildUpperBound(declaringType, processingEnv);
      } else if (declaringType.getKind() == TypeKind.TYPEVAR) {
        declaringType = ((TypeVariable) declaringType).getUpperBound();
      }
    }
    TypeElement typeElement = TypesUtils.getTypeElement(declaringType);
    if (ElementUtils.enclosingTypeElement(field).equals(typeElement)) {
      // If the field is declared in the accessedVia class, then the field in the invariant
      // cannot be this field, even if the field has the same name.
      return;
    }

    FieldInvariants invariants = getFieldInvariants(typeElement);
    if (invariants == null) {
      return;
    }
    List<AnnotationMirror> invariantAnnos = invariants.getQualifiersFor(field.getSimpleName());
    type.replaceAnnotations(invariantAnnos);
  }

  /**
   * Returns the field invariants for the given class, as expressed by the user in {@link
   * FieldInvariant @FieldInvariant} method annotations.
   *
   * <p>Subclasses can implement their own field invariant annotations if {@link
   * FieldInvariant @FieldInvariant} is not expressive enough. They must override this method to
   * properly create AnnotationMirror and also override {@link
   * #getFieldInvariantDeclarationAnnotations()} to return their field invariants.
   *
   * @param element class for which to get invariants
   * @return field invariants for {@code element}
   */
  public @Nullable FieldInvariants getFieldInvariants(TypeElement element) {
    if (element == null) {
      return null;
    }
    AnnotationMirror fieldInvarAnno = getDeclAnnotation(element, FieldInvariant.class);
    if (fieldInvarAnno == null) {
      return null;
    }
    List<String> fields =
        AnnotationUtils.getElementValueArray(
            fieldInvarAnno, fieldInvariantFieldElement, String.class);
    List<@CanonicalName Name> classes =
        AnnotationUtils.getElementValueClassNames(fieldInvarAnno, fieldInvariantQualifierElement);
    List<AnnotationMirror> qualifiers =
        CollectionsP.mapList(
            name ->
                // Calling AnnotationBuilder.fromName (which ignores
                // elements/fields) is acceptable because @FieldInvariant
                // does not handle classes with elements/fields.
                AnnotationBuilder.fromName(elements, name),
            classes);
    if (qualifiers.size() == 1) {
      while (fields.size() > qualifiers.size()) {
        qualifiers.add(qualifiers.get(0));
      }
    }
    if (fields.size() != qualifiers.size()) {
      // The user wrote a malformed @FieldInvariant annotation, so just return a malformed
      // FieldInvariants object.  The BaseTypeVisitor will issue an error.
      return new FieldInvariants(fields, qualifiers, this);
    }

    // Only keep qualifiers that are supported by this checker.  (The other qualifiers cannot
    // be checked by this checker, so they must be ignored.)
    List<String> annotatedFields = new ArrayList<>();
    List<AnnotationMirror> supportedQualifiers = new ArrayList<>();
    for (int i = 0; i < fields.size(); i++) {
      if (isSupportedQualifier(qualifiers.get(i))) {
        annotatedFields.add(fields.get(i));
        supportedQualifiers.add(qualifiers.get(i));
      }
    }
    if (annotatedFields.isEmpty()) {
      return null;
    }

    return new FieldInvariants(annotatedFields, supportedQualifiers, this);
  }

  /**
   * Returns the element of {@code annoTrees} that is a use of one of the field invariant
   * annotations (as specified via {@link #getFieldInvariantDeclarationAnnotations()}). If one isn't
   * found, null is returned.
   *
   * @param annoTrees list of trees to search; the result is one of the list elements, or null
   * @return the AnnotationTree that is a use of one of the field invariant annotations, or null if
   *     one isn't found
   */
  public @Nullable AnnotationTree getFieldInvariantAnnotationTree(
      @Nullable List<? extends AnnotationTree> annoTrees) {
    List<AnnotationMirror> annos = TreeUtils.annotationsFromTypeAnnotationTrees(annoTrees);
    for (int i = 0; i < annos.size(); i++) {
      for (Class<? extends Annotation> clazz : getFieldInvariantDeclarationAnnotations()) {
        if (areSameByClass(annos.get(i), clazz)) {
          return annoTrees.get(i);
        }
      }
    }
    return null;
  }

  /** The classes of field invariant annotations. */
  private Set<Class<? extends Annotation>> fieldInvariantDeclarationAnnotations =
      Collections.singleton(FieldInvariant.class);

  /**
   * Returns the set of classes of field invariant annotations.
   *
   * @return the set of classes of field invariant annotations
   */
  protected Set<Class<? extends Annotation>> getFieldInvariantDeclarationAnnotations() {
    return fieldInvariantDeclarationAnnotations;
  }

  /**
   * Adapts the upper bounds of the type variables of a class relative to the type instantiation. In
   * some type systems, the upper bounds depend on the instantiation of the class. For example, in
   * the Generic Universe Type system, consider a class declaration
   *
   * <pre>{@code   class C<X extends @Peer Object> }</pre>
   *
   * then the instantiation
   *
   * <pre>{@code   @Rep C<@Rep Object> }</pre>
   *
   * is legal. The upper bounds of class C have to be adapted by the main modifier.
   *
   * <p>An example of an adaptation follows. Suppose I have a declaration:
   *
   * <pre>{@code  class MyClass<E extends List<E>>}</pre>
   *
   * And an instantiation:
   *
   * <pre>{@code  new MyClass<@NonNull String>()}</pre>
   *
   * <p>The upper bound of E adapted to the argument String would be {@code List<@NonNull String>}
   * and the lower bound would be an AnnotatedNullType.
   *
   * <p>TODO: ensure that this method is consistently used instead of directly querying the type
   * variables.
   *
   * @param type the use of the type
   * @param element the corresponding element
   * @return the adapted bounds of the type parameters
   */
  public List<AnnotatedTypeParameterBounds> typeVariablesFromUse(
      AnnotatedDeclaredType type, TypeElement element) {

    AnnotatedDeclaredType generic = getAnnotatedType(element);
    List<AnnotatedTypeMirror> targs = type.getTypeArguments();
    List<AnnotatedTypeMirror> tvars = generic.getTypeArguments();

    assert targs.size() == tvars.size()
        : "Mismatch in type argument size between " + type + " and " + generic;

    // System.err.printf("TVFU%n  type: %s%n  generic: %s%n", type, generic);

    Map<TypeVariable, AnnotatedTypeMirror> typeParamToTypeArg = new HashMap<>();

    AnnotatedDeclaredType enclosing = type;
    while (enclosing != null) {
      List<AnnotatedTypeMirror> enclosingTArgs = enclosing.getTypeArguments();
      AnnotatedDeclaredType declaredType =
          getAnnotatedType((TypeElement) enclosing.getUnderlyingType().asElement());
      List<AnnotatedTypeMirror> enclosingTVars = declaredType.getTypeArguments();
      for (int i = 0; i < enclosingTArgs.size(); i++) {
        AnnotatedTypeVariable enclosingTVar = (AnnotatedTypeVariable) enclosingTVars.get(i);
        typeParamToTypeArg.put(enclosingTVar.getUnderlyingType(), enclosingTArgs.get(i));
      }
      enclosing = enclosing.getEnclosingType();
    }

    List<AnnotatedTypeParameterBounds> res = new ArrayList<>(tvars.size());

    for (AnnotatedTypeMirror atm : tvars) {
      AnnotatedTypeVariable atv = (AnnotatedTypeVariable) atm;
      AnnotatedTypeMirror upper =
          typeVarSubstitutor.substitute(typeParamToTypeArg, atv.getUpperBound());
      AnnotatedTypeMirror lower =
          typeVarSubstitutor.substitute(typeParamToTypeArg, atv.getLowerBound());
      res.add(new AnnotatedTypeParameterBounds(upper, lower));
    }
    return res;
  }

  /**
   * Creates and returns an AnnotatedNullType qualified with {@code annotations}.
   *
   * @param annotations the set of AnnotationMirrors to qualify the returned type with
   * @return AnnotatedNullType qualified with {@code annotations}
   */
  public AnnotatedNullType getAnnotatedNullType(Set<? extends AnnotationMirror> annotations) {
    AnnotatedTypeMirror.AnnotatedNullType nullType =
        (AnnotatedNullType) toAnnotatedType(processingEnv.getTypeUtils().getNullType(), false);
    nullType.addAnnotations(annotations);
    return nullType;
  }

  // **********************************************************************
  // Utilities method for getting specific types from trees or elements
  // **********************************************************************

  /**
   * Returns the implicit receiver type of an expression tree.
   *
   * <p>The result is null for expressions that don't have a receiver, e.g., for a local variable or
   * method parameter access. The result is also null for expressions that have an explicit
   * receiver.
   *
   * <p>Clients should generally call {@link #getReceiverType}.
   *
   * @param tree the expression that might have an implicit receiver
   * @return the type of the implicit receiver. Returns null if the expression has an explicit
   *     receiver or doesn't have a receiver.
   */
  protected @Nullable AnnotatedDeclaredType getImplicitReceiverType(ExpressionTree tree) {
    assert (tree instanceof IdentifierTree
            || tree instanceof MemberSelectTree
            || tree instanceof MethodInvocationTree
            || tree instanceof NewClassTree)
        : "Unexpected tree kind: " + tree.getKind();

    // Return null if the element kind has no receiver.
    Element element = TreeUtils.elementFromUse(tree);
    assert element != null : "Unexpected null element for tree: " + tree;
    if (!ElementUtils.hasReceiver(element)) {
      return null;
    }

    // Return null if the receiver is explicit.
    if (TreeUtils.getReceiverTree(tree) != null) {
      return null;
    }

    TypeElement elementOfImplicitReceiver = ElementUtils.enclosingTypeElement(element);
    if (tree instanceof NewClassTree) {
      if (elementOfImplicitReceiver.getEnclosingElement() != null) {
        elementOfImplicitReceiver =
            ElementUtils.enclosingTypeElement(elementOfImplicitReceiver.getEnclosingElement());
      } else {
        elementOfImplicitReceiver = null;
      }
      if (elementOfImplicitReceiver == null) {
        // If the typeElt does not have an enclosing class, then the NewClassTree
        // does not have an implicit receiver.
        return null;
      }
    }

    TypeMirror typeOfImplicitReceiver = elementOfImplicitReceiver.asType();
    AnnotatedDeclaredType thisType = getSelfType(tree);
    if (thisType == null) {
      return null;
    }
    // An implicit receiver is the first enclosing type that is a subtype of the type where the
    // element is declared.
    while (thisType != null
        && !TypesUtils.isErasedSubtype(
            thisType.getUnderlyingType(), typeOfImplicitReceiver, types)) {
      thisType = thisType.getEnclosingType();
    }
    return thisType;
  }

  /**
   * Returns the type of {@code this} at the location of {@code tree}. Returns {@code null} if
   * {@code tree} is in a location where {@code this} has no meaning, such as the body of a static
   * method.
   *
   * <p>The parameter is an arbitrary tree and does not have to mention "this", either explicitly or
   * implicitly. This method can be overridden for type-system-specific behavior.
   *
   * @param tree location used to decide the type of {@code this}
   * @return the type of {@code this} at the location of {@code tree}, or null if there is none
   */
  public @Nullable AnnotatedDeclaredType getSelfType(Tree tree) {
    if (debugGat) {
      logGat("getSelfType(%s) of kind %s%n", tree, tree.getKind());
    }
    if (TreeUtils.isClassTree(tree)) {
      TypeElement classElt = TreeUtils.elementFromDeclaration((ClassTree) tree);
      if (classElt == null) {
        // No element exists for certain kinds of anonymous classes.
        return null;
      }
      return getAnnotatedType(classElt);
    }

    Tree enclosingTree = getEnclosingClassOrMethod(tree);
    if (enclosingTree == null) {
      // tree is inside an annotation, where "this" is not allowed. So, no self type exists.
      return null;
    } else if (enclosingTree instanceof MethodTree enclosingMethod) {
      if (TreeUtils.isConstructor(enclosingMethod)) {
        return (AnnotatedDeclaredType) getAnnotatedType(enclosingMethod).getReturnType();
      } else {
        return getAnnotatedType(enclosingMethod).getReceiverType();
      }
    } else if (TreeUtils.isClassTree(enclosingTree)) {
      return (AnnotatedDeclaredType) getAnnotatedType(enclosingTree);
    }
    return null;
  }

  /** A set containing class, method, and annotation tree kinds. */
  private static final Set<Tree.Kind> classMethodAnnotationKinds =
      EnumSet.copyOf(TreeUtils.classTreeKinds());

  static {
    classMethodAnnotationKinds.add(Tree.Kind.METHOD);
    classMethodAnnotationKinds.add(Tree.Kind.TYPE_ANNOTATION);
    classMethodAnnotationKinds.add(Tree.Kind.ANNOTATION);
  }

  /**
   * Returns the innermost enclosing method or class tree of {@code tree}. If {@code tree} is
   * artificial (that is, created by dataflow), then {@link #artificialTreeToEnclosingElementMap} is
   * used to find the enclosing tree.
   *
   * <p>If the tree is inside an annotation, then {@code null} is returned.
   *
   * @param tree tree whose innermost enclosing method or class to return
   * @return the innermost enclosing method or class tree of {@code tree}, or {@code null} if {@code
   *     tree} is inside an annotation
   */
  public @Nullable Tree getEnclosingClassOrMethod(Tree tree) {
    TreePath path = getPath(tree);
    Tree enclosing = TreePathUtil.enclosingOfKind(path, classMethodAnnotationKinds);
    if (enclosing != null) {
      if (enclosing.getKind() == Tree.Kind.ANNOTATION
          || enclosing.getKind() == Tree.Kind.TYPE_ANNOTATION) {
        return null;
      }
      return enclosing;
    }
    Element e = getEnclosingElementForArtificialTree(tree);
    if (e != null) {
      Element enclosingMethodOrClass = e;
      while (enclosingMethodOrClass != null
          && enclosingMethodOrClass.getKind() != ElementKind.METHOD
          && !enclosingMethodOrClass.getKind().isClass()
          && !enclosingMethodOrClass.getKind().isInterface()) {
        enclosingMethodOrClass = enclosingMethodOrClass.getEnclosingElement();
      }
      return declarationFromElement(enclosingMethodOrClass);
    }
    return TreePathUtil.enclosingClass(path);
  }

  /**
   * Returns the {@link AnnotatedTypeMirror} of the enclosing type at the location of {@code tree}
   * that is the same type as {@code typeElement}.
   *
   * @param typeElement type of the enclosing type to return
   * @param tree location to use
   * @return the enclosing type at the location of {@code tree} that is the same type as {@code
   *     typeElement}
   * @throws BugInCF if no type that encloses {@code tree} is the same type as {@code typeElement}
   */
  public AnnotatedDeclaredType getEnclosingType(TypeElement typeElement, Tree tree) {
    AnnotatedDeclaredType thisType = getSelfType(tree);
    while (thisType != null
        && !TypesUtils.isErasedSameType(
            thisType.getUnderlyingType(), typeElement.asType(), types)) {
      thisType = thisType.getEnclosingType();
    }
    if (thisType == null) {
      throw new BugInCF("No type that encloses %s is %s", tree, typeElement);
    }
    return thisType;
  }

  /**
   * Returns the {@link AnnotatedTypeMirror} of the enclosing type at the location of {@code tree}
   * that is a subtype of {@code typeElement}.
   *
   * @param typeElement supertype of the enclosing type to return
   * @param tree location to use
   * @return the enclosing type at the location of {@code tree} that is a subtype of {@code
   *     typeElement}
   * @throws BugInCF if no type that encloses {@code tree} is a subtype of {@code typeElement}
   */
  public AnnotatedDeclaredType getEnclosingSubType(TypeElement typeElement, Tree tree) {
    AnnotatedDeclaredType thisType = getSelfType(tree);
    while (thisType != null
        && !TypesUtils.isErasedSubtype(thisType.getUnderlyingType(), typeElement.asType(), types)) {
      thisType = thisType.getEnclosingType();
    }
    if (thisType == null) {
      throw new BugInCF("No type that encloses %s is a subtype of %s", tree, typeElement);
    }
    return thisType;
  }

  /**
   * Returns the receiver type of the expression tree, which might be the type of an implicit {@code
   * this}. Returns null if the expression has no explicit or implicit receiver.
   *
   * @param expression the expression for which to determine the receiver type
   * @return the type of the receiver of expression
   */
  public final @Nullable AnnotatedTypeMirror getReceiverType(ExpressionTree expression) {
    ExpressionTree receiver = TreeUtils.getReceiverTree(expression);
    if (receiver != null) {
      return getAnnotatedType(receiver);
    }

    Element element = TreeUtils.elementFromTree(expression);
    if (element != null && ElementUtils.hasReceiver(element)) {
      // The tree references an element that has a receiver, but the tree does not have an
      // explicit receiver. So, the tree must have an implicit receiver of "this" or
      // "Outer.this".
      return getImplicitReceiverType(expression);
    } else {
      return null;
    }
  }

  /**
   * The type for an instantiated generic method or constructor.
   *
   * @param executableType the method's/constructor's type
   * @param typeArgs the types of the generic type arguments
   */
  public record ParameterizedExecutableType(
      AnnotatedExecutableType executableType, List<AnnotatedTypeMirror> typeArgs) {

    /** Creates a ParameterizedExecutableType. */
    public ParameterizedExecutableType {}

    @Override
    public String toString() {
      if (typeArgs.isEmpty()) {
        return executableType.toString();
      } else {
        StringJoiner typeArgsString = new StringJoiner(",", "<", ">");
        for (AnnotatedTypeMirror atm : typeArgs) {
          typeArgsString.add(atm.toString());
        }
        return typeArgsString + " " + executableType.toString();
      }
    }
  }

  /**
   * Determines the type of the invoked method based on the passed method invocation tree.
   *
   * <p>The returned method type has all type variables resolved, whether based on receiver type,
   * passed type parameters if any, and method invocation parameter.
   *
   * <p>Subclasses can override this method to customize inference of types or qualifiers based on
   * method invocation parameters.
   *
   * <p>As an implementation detail, this method depends on {@link AnnotatedTypes#asMemberOf(Types,
   * AnnotatedTypeFactory, AnnotatedTypeMirror, Element)}, and customization based on receiver type
   * should be in accordance with its specification.
   *
   * <p>The return type is a pair of the type of the invoked method and the (inferred) type
   * arguments. Note that neither the explicitly passed nor the inferred type arguments are
   * guaranteed to be subtypes of the corresponding upper bounds. See method {@link
   * org.checkerframework.common.basetype.BaseTypeVisitor#checkTypeArguments} for the checks of type
   * argument well-formedness.
   *
   * <p>Note that "this" and "super" constructor invocations are also handled by this method
   * (explicit or implicit ones, at the beginning of a constructor). Method {@link
   * #constructorFromUse(NewClassTree)} is only used for a constructor invocation in a "new"
   * expression.
   *
   * @param tree the method invocation tree
   * @return the type of the invoked method and any (explicit or inferred) type arguments
   */
  public final ParameterizedExecutableType methodFromUse(MethodInvocationTree tree) {
    return methodFromUse(tree, true);
  }

  /**
   * Returns the same as {@link #methodFromUse(MethodInvocationTree)}, but without inferred type
   * arguments.
   *
   * @param tree a method invocation tree
   * @return the type of the invoked method and any explicit type arguments
   */
  public ParameterizedExecutableType methodFromUseWithoutTypeArgInference(
      MethodInvocationTree tree) {
    return methodFromUse(tree, false);
  }

  /**
   * The implementation of {@link #methodFromUse(MethodInvocationTree)} and {@link
   * #methodFromUseWithoutTypeArgInference(MethodInvocationTree)}.
   *
   * <p>Type argument inference calls this method with {@code inferTypeArgs} false, possibly while
   * it is inferring the type of an argument of {@code tree}. An override must not compute the type
   * of an argument (for example, by calling {@link #getAnnotatedType(Tree)}) when {@code
   * inferTypeArgs} is false: if the argument is a poly expression, doing so re-enters inference and
   * recurses infinitely.
   *
   * @param tree a method invocation tree
   * @param inferTypeArgs true if type arguments should be inferred
   * @return the type of the invoked method, any explicit type arguments, and if {@code
   *     inferTypeArgs} is true, any inferred type arguments
   */
  protected ParameterizedExecutableType methodFromUse(
      MethodInvocationTree tree, boolean inferTypeArgs) {
    ExecutableElement methodElt = TreeUtils.elementFromUse(tree);
    AnnotatedTypeMirror receiverType = getReceiverType(tree);
    if (TreeUtils.isSuperConstructorCall(tree)) {
      // A super() call has no receiver, and it should be view-point adapted as if "this" is the
      // receiver.  In `outer.super(...)`, `outer` is the enclosing instance rather than the
      // receiver; using it here would lose the instantiation of the superclass's own type
      // variables, which comes from the direct superclass type, as in
      // `class Sub extends Gen<String>.Inner<Integer>`.
      AnnotatedTypeMirror selfType = getSelfType(tree);
      if (selfType != null) {
        receiverType = selfType;
      }
    }
    if (receiverType != null && receiverType.getKind() == TypeKind.DECLARED) {
      receiverType = applyCaptureConversion(receiverType);
    }

    ParameterizedExecutableType result =
        methodFromUse(tree, methodElt, receiverType, inferTypeArgs);
    if (checker.shouldResolveReflection()
        && reflectionResolver.isReflectiveMethodInvocation(tree)) {
      result = reflectionResolver.resolveReflectiveCall(this, tree, result);
    }

    AnnotatedExecutableType method = result.executableType;
    if (AnnotatedTypes.isTypeArgOfRawType(method.getReturnType())) {
      // Get the correct Java type from the tree and use it as the upper bound of the
      // wildcard.
      TypeMirror tm = TreeUtils.typeOf(tree);
      AnnotatedTypeMirror t = toAnnotatedType(tm, false);

      AnnotatedWildcardType wildcard = (AnnotatedWildcardType) method.getReturnType();
      if (ignoreRawTypeArguments) {
        // Remove the annotations so that default annotations are used instead.
        // (See call to addDefaultAnnotations below.)
        t.clearPrimaryAnnotations();
      } else {
        t.replaceAnnotations(wildcard.getExtendsBound().getPrimaryAnnotations());
      }
      wildcard.setExtendsBound(t);
      addDefaultAnnotations(wildcard);
    }

    return result;
  }

  /**
   * Determines the type of the invoked method based on the passed expression tree, executable
   * element, and receiver type.
   *
   * @param tree either a MethodInvocationTree or a MemberReferenceTree
   * @param methodElt the element of the referenced method
   * @param receiverType the type of the receiver
   * @return the type of the method being invoked with tree and the (inferred) type arguments
   * @see #methodFromUse(MethodInvocationTree)
   */
  public final ParameterizedExecutableType methodFromUse(
      ExpressionTree tree, ExecutableElement methodElt, AnnotatedTypeMirror receiverType) {
    return methodFromUse(tree, methodElt, receiverType, true);
  }

  /**
   * Returns the same as {@link #methodFromUse(ExpressionTree, ExecutableElement,
   * AnnotatedTypeMirror)}, but without inferred type arguments.
   *
   * @param tree either a MethodInvocationTree or a MemberReferenceTree
   * @param methodElt the element of the referenced method
   * @param receiverType the type of the receiver
   * @return the type of the method being invoked with tree without inferring type arguments
   */
  public final ParameterizedExecutableType methodFromUseWithoutTypeArgInference(
      ExpressionTree tree, ExecutableElement methodElt, AnnotatedTypeMirror receiverType) {
    return methodFromUse(tree, methodElt, receiverType, false);
  }

  /**
   * The implementation of {@link #methodFromUse(ExpressionTree, ExecutableElement,
   * AnnotatedTypeMirror)} and {@link #methodFromUseWithoutTypeArgInference(ExpressionTree,
   * ExecutableElement, AnnotatedTypeMirror)}.
   *
   * <p>Type argument inference calls this method with {@code inferTypeArgs} false, possibly while
   * it is inferring the type of an argument of {@code tree}. An override must not compute the type
   * of an argument (for example, by calling {@link #getAnnotatedType(Tree)}) when {@code
   * inferTypeArgs} is false: if the argument is a poly expression, doing so re-enters inference and
   * recurses infinitely.
   *
   * @param tree either a MethodInvocationTree or a MemberReferenceTree
   * @param methodElt the element of the referenced method
   * @param receiverType the type of the receiver
   * @param inferTypeArgs true if type arguments should be inferred
   * @return the type of the invoked method
   */
  protected ParameterizedExecutableType methodFromUse(
      ExpressionTree tree,
      ExecutableElement methodElt,
      AnnotatedTypeMirror receiverType,
      boolean inferTypeArgs) {
    AnnotatedExecutableType memberTypeWithoutOverrides =
        getAnnotatedType(methodElt); // get unsubstituted type
    AnnotatedExecutableType memberTypeWithOverrides =
        applyFakeOverrides(receiverType, methodElt, memberTypeWithoutOverrides);
    memberTypeWithOverrides = applyRecordTypesToAccessors(methodElt, memberTypeWithOverrides);
    methodFromUsePreSubstitution(tree, memberTypeWithOverrides, inferTypeArgs);

    AnnotatedExecutableType methodType =
        AnnotatedTypes.asMemberOf(types, this, receiverType, methodElt, memberTypeWithOverrides);
    List<AnnotatedTypeMirror> typeargs = new ArrayList<>(methodElt.getTypeParameters().size());

    TypeArguments typeArguments =
        AnnotatedTypes.findTypeArguments(this, tree, methodElt, methodType, inferTypeArgs);
    Map<TypeVariable, AnnotatedTypeMirror> typeParamToTypeArg = typeArguments.typeArguments();
    if (!typeParamToTypeArg.isEmpty()) {
      for (AnnotatedTypeVariable tv : methodType.getTypeVariables()) {
        typeargs.add(typeParamToTypeArg.get(tv.getUnderlyingType()));
      }
      methodType =
          (AnnotatedExecutableType) typeVarSubstitutor.substitute(typeParamToTypeArg, methodType);
    }

    if (typeArguments.inferenceCrash() && tree instanceof MethodInvocationTree) {
      // If inference crashed, then the return type will not be the correct Java type.  This
      // can cause crashes elsewhere in the framework.  To avoid those crashes, create an ATM
      // with the correct Java type and default annotations.  (If inference crashes an error
      // will be issued in the BaseTypeVisitor.)
      TypeMirror type = TreeUtils.typeOf(tree);
      AnnotatedTypeMirror returnType = AnnotatedTypeMirror.createType(type, this, false);
      addDefaultAnnotations(returnType);
      methodType.setReturnType(returnType);
    } else if (typeArguments.uncheckedConversion()) {
      methodType.setReturnType(methodType.getReturnType().getErased());
    }

    if (tree instanceof MethodInvocationTree
        && TreeUtils.isMethodInvocation(tree, objectGetClass, processingEnv)) {
      adaptGetClassReturnTypeToReceiver(methodType, receiverType, tree);
    }

    return new ParameterizedExecutableType(methodType, typeargs);
  }

  /**
   * Given a member and its type, returns the type with fake overrides applied to it.
   *
   * @param receiverType the type of the class that contains member (or a subtype of it)
   * @param member a type member, such as a method or field
   * @param memberType the type of {@code member}
   * @return {@code memberType}, adjusted according to fake overrides
   */
  private AnnotatedExecutableType applyFakeOverrides(
      AnnotatedTypeMirror receiverType, Element member, AnnotatedExecutableType memberType) {
    // Currently, handle only methods, not fields.  TODO: Handle fields.
    if (memberType.getKind() != TypeKind.EXECUTABLE) {
      return memberType;
    }

    AnnotationFileElementTypes afet = stubTypes;
    AnnotatedExecutableType methodType = afet.getFakeOverride(member, receiverType);
    if (methodType == null) {
      methodType = memberType;
    }
    return methodType;
  }

  /**
   * Given a method, checks if there is: a record component with the same name AND the record
   * component has an annotation AND the method has no arguments. If so, replaces the annotations on
   * the method return type with those from the record type in the same hierarchy.
   *
   * @param member a method or constructor
   * @param memberType the type of the method/constructor; side-effected by this method
   * @return {@code memberType} with annotations replaced if applicable
   */
  private AnnotatedExecutableType applyRecordTypesToAccessors(
      ExecutableElement member, AnnotatedExecutableType memberType) {
    if (memberType.getKind() != TypeKind.EXECUTABLE) {
      throw new BugInCF(
          "member %s has type %s of kind %s", member, memberType, memberType.getKind());
    }

    stubTypes.injectRecordComponentType(types, member, memberType);

    return memberType;
  }

  /**
   * A callback method for the AnnotatedTypeFactory subtypes to customize the handling of the
   * declared method type before type variable substitution.
   *
   * @param tree either a method invocation or a member reference tree
   * @param type declared method type before type variable substitution
   * @param resolvePolyQuals if true, resolve polymorphic qualifiers
   */
  protected void methodFromUsePreSubstitution(
      ExpressionTree tree, AnnotatedExecutableType type, boolean resolvePolyQuals) {
    assert tree instanceof MethodInvocationTree || tree instanceof MemberReferenceTree;
  }

  /**
   * Java special-cases the return type of {@link java.lang.Class#getClass() getClass()}. Though the
   * method has a return type of {@code Class<?>}, the compiler special-cases this return type and
   * changes the bound of the type argument to the erasure of the receiver type. For example:
   *
   * <ul>
   *   <li>{@code x.getClass()} has the type {@code Class< ? extends erasure_of_x >}
   *   <li>{@code someInteger.getClass()} has the type {@code Class< ? extends Integer >}
   * </ul>
   *
   * @param getClassType this must be a type representing a call to Object.getClass; otherwise, a
   *     runtime exception will be thrown. It is modified by side effect.
   * @param receiverType the receiver type of the method invocation (not the declared receiver type)
   * @param tree getClass method invocation tree
   */
  protected void adaptGetClassReturnTypeToReceiver(
      AnnotatedExecutableType getClassType, AnnotatedTypeMirror receiverType, ExpressionTree tree) {

    TypeMirror type = TreeUtils.typeOf(tree);
    AnnotatedTypeMirror returnType = AnnotatedTypeMirror.createType(type, this, false);

    if (returnType == null
        || (returnType.getKind() != TypeKind.DECLARED)
        || ((AnnotatedDeclaredType) returnType).getTypeArguments().size() != 1) {
      throw new BugInCF(
          "Unexpected type passed to AnnotatedTypes.adaptGetClassReturnTypeToReceiver%n"
              + "getClassType=%s%nreceiverType=%s",
          getClassType, receiverType);
    }

    AnnotatedWildcardType classWildcardArg =
        (AnnotatedWildcardType)
            ((AnnotatedDeclaredType) getClassType.getReturnType()).getTypeArguments().get(0);
    getClassType.setReturnType(returnType);

    // Usually, the only locations that will add annotations to the return type are getClass in
    // stub files defaults and propagation tree annotator.  Since getClass is final they cannot
    // come from source code.  Also, since the newBound is an erased type we have no type
    // arguments.  So, we just copy the annotations from the bound of the declared type to the
    // new bound.
    AnnotationMirrorSet newAnnos = new AnnotationMirrorSet();
    AnnotationMirrorSet receiverTypeBoundAnnos =
        getTypeDeclarationBounds(receiverType.getErased().getUnderlyingType());
    AnnotationMirrorSet wildcardBoundAnnos = classWildcardArg.getAnnotations();
    for (AnnotationMirror receiverTypeBoundAnno : receiverTypeBoundAnnos) {
      AnnotationMirror wildcardAnno =
          qualHierarchy.findAnnotationInSameHierarchy(wildcardBoundAnnos, receiverTypeBoundAnno);
      if (typeHierarchy.isSubtypeShallowEffective(receiverTypeBoundAnno, classWildcardArg)) {
        newAnnos.add(receiverTypeBoundAnno);
      } else {
        newAnnos.add(wildcardAnno);
      }
    }
    AnnotatedTypeMirror newTypeArg =
        ((AnnotatedDeclaredType) getClassType.getReturnType()).getTypeArguments().get(0);
    ((AnnotatedTypeVariable) newTypeArg).getUpperBound().replaceAnnotations(newAnnos);
  }

  /**
   * Returns the element type of {@code expression}. This is usually the type of {@code
   * expression.iterator().next()}. If {@code expression} is an array, it is the component type of
   * the array.
   *
   * @param expression an expression whose type is an array or implements {@link Iterable}
   * @return the type of {@code expression.iterator().next()}, or if {@code expression} is an array,
   *     the component type of the array
   */
  public AnnotatedTypeMirror getIterableElementType(ExpressionTree expression) {
    return getIterableElementType(expression, getAnnotatedType(expression));
  }

  /**
   * Returns the element type of {@code iterableType}. This is usually the type of {@code
   * expression.iterator().next()}. If {@code expression} is an array, it is the component type of
   * the array.
   *
   * @param expression an expression whose type is an array or implements {@link Iterable}
   * @param iterableType the type of the expression
   * @return the type of {@code expression.iterator().next()}, or if {@code expression} is an array,
   *     the component type of the array
   */
  protected AnnotatedTypeMirror getIterableElementType(
      ExpressionTree expression, AnnotatedTypeMirror iterableType) {
    switch (iterableType.getKind()) {
      case ARRAY -> {
        return ((AnnotatedArrayType) iterableType).getComponentType();
      }
      case WILDCARD -> {
        return getIterableElementType(
            expression, ((AnnotatedWildcardType) iterableType).getExtendsBound().deepCopy());
      }
      case TYPEVAR -> {
        return getIterableElementType(
            expression, ((AnnotatedTypeVariable) iterableType).getUpperBound());
      }
      case INTERSECTION -> {
        // For example, the upper bound of `T extends Items & Marker`, where only `Items`
        // implements Iterable.  The DECLARED case's call to AnnotatedTypes.asSuper would not
        // handle an intersection whose Iterable bound is a type variable, such as the capture
        // `U & Marker` of `? extends U`, because AsSuperVisitor ignores such a bound.
        for (AnnotatedTypeMirror bound : ((AnnotatedIntersectionType) iterableType).getBounds()) {
          if (TypesUtils.isErasedSubtype(
              bound.getUnderlyingType(), iterableDeclType.getUnderlyingType(), types)) {
            return getIterableElementType(expression, bound);
          }
        }
        throw new BugInCF(
            "AnnotatedTypeFactory.getIterableElementType: no bound is iterable: " + iterableType);
      }
      case DECLARED -> {
        AnnotatedDeclaredType dt =
            AnnotatedTypes.asSuper(this, iterableType, this.iterableDeclType);
        if (dt.getTypeArguments().isEmpty()) {
          TypeElement e = ElementUtils.getTypeElement(processingEnv, Object.class);
          return getAnnotatedType(e);
        } else {
          return dt.getTypeArguments().get(0);
        }
        // TODO: Properly desugar Iterator.next(), which is needed if an annotated JDK has
        // annotations on Iterator#next.
        // The below doesn't work because methodFromUse() assumes that the expression tree
        // matches the method element.
        // TypeElement iteratorElement =
        //         ElementUtils.getTypeElement(processingEnv, Iterator.class);
        // AnnotatedTypeMirror iteratorType =
        //         AnnotatedTypeMirror.createType(iteratorElement.asType(), this, false);
        // Map<TypeVariable, AnnotatedTypeMirror> mapping = new HashMap<>();
        // mapping.put(
        //         (TypeVariable) iteratorElement.getTypeParameters().get(0).asType(),
        //          typeArg);
        // iteratorType = typeVarSubstitutor.substitute(mapping, iteratorType);
        // ExecutableElement next =
        //         TreeUtils.getMethod("java.util.Iterator", "next", 0, processingEnv);
        // ParameterizedExecutableType m = methodFromUse(expression, next, iteratorType);
        // return m.executableType.getReturnType();
      }
      default ->
          throw new BugInCF(
              "AnnotatedTypeFactory.getIterableElementType: not iterable type: " + iterableType);
    }
  }

  /**
   * Determines the type of the invoked constructor based on the passed new class tree.
   *
   * <p>The returned method type has all type variables resolved, whether based on receiver type,
   * passed type parameters if any, and constructor invocation parameter.
   *
   * <p>Subclasses can override this method to customize inference of types or qualifiers based on
   * constructor invocation parameters.
   *
   * <p>As an implementation detail, this method depends on {@link AnnotatedTypes#asMemberOf(Types,
   * AnnotatedTypeFactory, AnnotatedTypeMirror, Element)}, and customization based on receiver type
   * should be in accordance with its specification.
   *
   * <p>The return type is a pair of the type of the invoked constructor and the (inferred) type
   * arguments. Note that neither the explicitly passed nor the inferred type arguments are
   * guaranteed to be subtypes of the corresponding upper bounds. See method {@link
   * org.checkerframework.common.basetype.BaseTypeVisitor#checkTypeArguments} for the checks of type
   * argument well-formedness.
   *
   * <p>Note that "this" and "super" constructor invocations are handled by method {@link
   * #methodFromUse}. This method only handles constructor invocations in a "new" expression.
   *
   * @param tree the constructor invocation tree
   * @return the annotated type of the invoked constructor (as an executable type) and the
   *     (inferred) type arguments
   */
  public ParameterizedExecutableType constructorFromUse(NewClassTree tree) {
    return constructorFromUse(tree, true);
  }

  /**
   * The same as {@link #constructorFromUse(NewClassTree)}, but no type arguments are inferred.
   *
   * @param tree the constructor invocation tree
   * @return the annotated type of the invoked constructor (as an executable type) and the explicit
   *     type arguments
   */
  public ParameterizedExecutableType constructorFromUseWithoutTypeArgInference(NewClassTree tree) {
    return constructorFromUse(tree, false);
  }

  /**
   * Gets the type of the resulting constructor call of a MemberReferenceTree.
   *
   * @param memberReferenceTree MemberReferenceTree where the member is a constructor
   * @param constructorType AnnotatedExecutableType of the declaration of the constructor
   * @return AnnotatedTypeMirror of the resulting type of the constructor
   */
  public AnnotatedTypeMirror getResultingTypeOfConstructorMemberReference(
      MemberReferenceTree memberReferenceTree, AnnotatedExecutableType constructorType) {
    assert memberReferenceTree.getMode() == MemberReferenceTree.ReferenceMode.NEW;

    // The return type for constructors should only have explicit annotations from the
    // constructor. The code below recreates some of the logic from TypeFromTree.visitNewClass
    // to do this.

    // The return type of the constructor will be the type of the expression of the member
    // reference tree.
    AnnotatedTypeMirror constructorReturnType =
        fromTypeTree(memberReferenceTree.getQualifierExpression());
    if (TreeUtils.needsTypeArgInference(memberReferenceTree)) {
      // If the method reference is missing type arguments, e.g. LinkedHashMap::new, then the
      // constructorReturnType will be raw.  So, use the return type from the constructor
      // instead.
      AnnotatedTypeMirror re = constructorType.getReturnType().deepCopy(false);
      re.clearPrimaryAnnotations();
      re.addAnnotations(constructorReturnType.getPrimaryAnnotations());
      constructorReturnType = re;
    }

    if (constructorReturnType.getKind() == TypeKind.DECLARED) {
      // Keep only explicit annotations and those from @Poly
      AnnotatedTypes.copyOnlyExplicitConstructorAnnotations(
          this, (AnnotatedDeclaredType) constructorReturnType, constructorType);
    }

    // Now add back defaulting.
    addComputedTypeAnnotations(memberReferenceTree.getQualifierExpression(), constructorReturnType);
    return constructorReturnType;
  }

  /**
   * The implementation of {@link #constructorFromUse(NewClassTree)} and {@link
   * #constructorFromUseWithoutTypeArgInference(NewClassTree)}.
   *
   * @param tree the constructor invocation tree
   * @param inferTypeArgs true if the type arguments should be inferred
   * @return the annotated type of the invoked constructor (as an executable type) and the type
   *     arguments
   */
  protected ParameterizedExecutableType constructorFromUse(
      NewClassTree tree, boolean inferTypeArgs) {
    // Get the annotations written on the new class tree.
    AnnotatedDeclaredType type =
        (AnnotatedDeclaredType) toAnnotatedType(TreeUtils.typeOf(tree), false);
    if (!TreeUtils.isDiamondTree(tree)) {
      if (tree.getClassBody() == null) {
        type.setTypeArguments(getExplicitNewClassClassTypeArgs(tree));
      }
    } else {
      type = getAnnotatedType(TypesUtils.getTypeElement(type.underlyingType));
      // Add explicit annotations below.
      type.clearPrimaryAnnotations();
    }

    AnnotationMirrorSet explicitAnnos = getExplicitNewClassAnnos(tree);
    type.addAnnotations(explicitAnnos);

    // Get the enclosing type of the constructor, if one exists.
    // this.new InnerClass()
    AnnotatedDeclaredType enclosingType = (AnnotatedDeclaredType) getReceiverType(tree);
    type.setEnclosingType(enclosingType);

    // Add computed annotations to the type.
    addComputedTypeAnnotations(tree, type);

    ExecutableElement ctor = TreeUtils.elementFromUse(tree);
    AnnotatedExecutableType con = getAnnotatedType(ctor); // get unsubstituted type
    constructorFromUsePreSubstitution(tree, con, inferTypeArgs);

    if (tree.getClassBody() != null) {
      // Because the anonymous constructor can't have explicit annotations on its parameters,
      // they are copied from the super constructor invoked in the anonymous constructor. To
      // do this:
      // 1. get unsubstituted type of the super constructor.
      // 2. adapt it to this call site.
      // 3. copy the parameters to the anonymous constructor, `con`.
      // 4. copy annotations on the return type to `con`.
      AnnotatedExecutableType superCon = getAnnotatedType(TreeUtils.getSuperConstructor(tree));
      constructorFromUsePreSubstitution(tree, superCon, inferTypeArgs);
      // no viewpoint adaptation needed for super invocation
      superCon = AnnotatedTypes.asMemberOf(types, this, type, superCon.getElement(), superCon);
      if (TreeUtils.isAnonymousConstructorWithExplicitEnclosingExpression(con.getElement(), tree)) {
        // If the anonymous class creation has an explicit enclosing expression, then the
        // enclosing instance is the first parameter of the anonymous constructor. For example,
        // class Outer { class Inner {} }
        //  outer.new Inner() {};
        // Then javac creates the following constructor:
        //  (.Outer x0) {
        //   x0.super();
        //   }
        // So the code below deals with this.
        // The enclosing instance is the receiver of the super constructor.
        AnnotatedDeclaredType superReceiver = superCon.getReceiverType();
        if (superReceiver == null) {
          throw new BugInCF("super constructor %s of %s has no receiver", superCon, tree);
        }
        List<AnnotatedTypeMirror> p = new ArrayList<>(superCon.getParameterTypes().size() + 1);
        if (con.getReceiverType() != null) {
          // Because the anonymous constructor doesn't have annotated receiver type,
          // we copy the receiver type from the super constructor invoked in the anonymous
          // constructor.
          con.setReceiverType(superReceiver);
        }
        p.add(superReceiver);
        p.addAll(1, superCon.getParameterTypes());
        con.setParameterTypes(p);
      } else {
        con.setParameterTypes(superCon.getParameterTypes());
      }
      Set<? extends AnnotationMirror> lub =
          qualHierarchy.leastUpperBoundsShallow(
              type.getPrimaryAnnotations(),
              type.getUnderlyingType(),
              superCon.getReturnType().getPrimaryAnnotations(),
              superCon.getReturnType().getUnderlyingType());
      con.getReturnType().replaceAnnotations(lub);
    } else {
      con = AnnotatedTypes.asMemberOf(types, this, type, ctor, con);
    }
    TypeArguments typeArguments =
        AnnotatedTypes.findTypeArguments(this, tree, ctor, con, inferTypeArgs);
    Map<TypeVariable, AnnotatedTypeMirror> typeParamToTypeArg =
        new HashMap<>(typeArguments.typeArguments());
    List<AnnotatedTypeMirror> typeargs;
    if (typeParamToTypeArg.isEmpty()) {
      typeargs = Collections.emptyList();
    } else {
      typeargs =
          CollectionsP.mapList(
              (AnnotatedTypeVariable tv) -> typeParamToTypeArg.get(tv.getUnderlyingType()),
              con.getTypeVariables());
    }

    con = (AnnotatedExecutableType) typeVarSubstitutor.substitute(typeParamToTypeArg, con);

    stubTypes.injectRecordComponentType(types, ctor, con);

    if (typeArguments.inferenceCrash()) {
      // If inference crashed, then the return type will not be the correct Java type.  This
      // can cause crashes elsewhere in the framework.  To avoid those crashes, create an ATM
      // with the correct Java type and default annotations.  (If inference crashes an error
      // will be issued in the BaseTypeVisitor.)
      TypeMirror typeTM = TreeUtils.typeOf(tree);
      AnnotatedTypeMirror returnType = AnnotatedTypeMirror.createType(typeTM, this, false);
      addDefaultAnnotations(returnType);
      con.setReturnType(returnType);
    }
    if (enclosingType != null) {
      // Reset the enclosing type because it can be substituted incorrectly.
      ((AnnotatedDeclaredType) con.getReturnType()).setEnclosingType(enclosingType);
    }
    if (type.isUnderlyingTypeRaw() || TypesUtils.isRaw(TreeUtils.typeOf(tree))) {
      ((AnnotatedDeclaredType) con.getReturnType()).setIsUnderlyingTypeRaw();
    }
    if (ctor.getEnclosingElement().getKind() == ElementKind.ENUM) {
      Set<AnnotationMirror> enumAnnos = getEnumConstructorQualifiers();
      con.getReturnType().replaceAnnotations(enumAnnos);
    }
    return new ParameterizedExecutableType(con, typeargs);
  }

  /**
   * Returns the annotations that should be applied to enum constructors. This implementation
   * returns an empty set. Subclasses can override to return a different set.
   *
   * @return the annotations that should be applied to enum constructors
   */
  protected Set<AnnotationMirror> getEnumConstructorQualifiers() {
    return Collections.emptySet();
  }

  /**
   * Returns the annotations explicitly written on a NewClassTree.
   *
   * <p>{@code new @HERE Class()}
   *
   * @param newClassTree a constructor invocation
   * @return the annotations explicitly written on a NewClassTree
   */
  public AnnotationMirrorSet getExplicitNewClassAnnos(NewClassTree newClassTree) {
    if (newClassTree.getClassBody() != null) {
      // In Java 17+, the annotations are on the identifier, so copy them.
      AnnotatedTypeMirror identifierType = fromTypeTree(newClassTree.getIdentifier());
      // In Java 11 and lower, if newClassTree creates an anonymous class, then annotations in
      // this location:
      //   new @HERE Class() {}
      // are not on the identifier newClassTree, but rather on the modifier newClassTree.
      List<? extends AnnotationTree> annoTrees =
          newClassTree.getClassBody().getModifiers().getAnnotations();
      // Add the annotations to an AnnotatedTypeMirror removes the annotations that are not
      // supported by this type system.
      identifierType.addAnnotations(TreeUtils.annotationsFromTypeAnnotationTrees(annoTrees));
      return identifierType.getPrimaryAnnotations();
    } else {
      return fromTypeTree(newClassTree.getIdentifier()).getPrimaryAnnotations();
    }
  }

  /**
   * Returns the partially-annotated explicit class type arguments of the new class tree. The {@code
   * AnnotatedTypeMirror}s include only the annotations explicitly written on the explicit type
   * arguments. (If {@code newClass} uses a diamond operator, this method returns the empty list.)
   * For example, when called with {@code new MyClass<@HERE String>()} this method would return a
   * list containing {@code @HERE String}.
   *
   * @param newClass a new class tree
   * @return the partially annotated {@code AnnotatedTypeMirror}s for the (explicit) class type
   *     arguments of the new class tree
   */
  protected List<AnnotatedTypeMirror> getExplicitNewClassClassTypeArgs(NewClassTree newClass) {
    if (!TreeUtils.isDiamondTree(newClass)) {
      return ((AnnotatedDeclaredType) fromTypeTree(newClass.getIdentifier())).getTypeArguments();
    }
    return Collections.emptyList();
  }

  /**
   * A callback method for the AnnotatedTypeFactory subtypes to customize the handling of the
   * declared constructor type before type variable substitution.
   *
   * @param tree a NewClassTree from constructorFromUse()
   * @param type declared method type before type variable substitution
   * @param resolvePolyQuals if true, resolve polymorphic qualifiers
   */
  protected void constructorFromUsePreSubstitution(
      NewClassTree tree, AnnotatedExecutableType type, boolean resolvePolyQuals) {}

  /**
   * Returns the return type of the method {@code m}.
   *
   * @param m tree of a method declaration
   * @return the return type of the method
   */
  public AnnotatedTypeMirror getMethodReturnType(MethodTree m) {
    AnnotatedExecutableType methodType = getAnnotatedType(m);
    AnnotatedTypeMirror ret = methodType.getReturnType();
    return ret;
  }

  /**
   * Returns the return type of the method {@code m} at the return statement {@code r}. This
   * implementation just calls {@link #getMethodReturnType(MethodTree)}, but subclasses can override
   * this method to change the type based on the return statement.
   *
   * @param m tree of a method declaration
   * @param r a return statement within method {@code m}
   * @return the return type of the method {@code m} at the return statement {@code r}
   */
  public AnnotatedTypeMirror getMethodReturnType(MethodTree m, ReturnTree r) {
    return getMethodReturnType(m);
  }

  /**
   * Returns the annotated boxed type of the given primitive type. In each hierarchy in which {@link
   * #getBoxedAnnotations} computes an annotation from the primary annotations of the given type,
   * the returned type has that annotation. In each other hierarchy, the returned type has the
   * annotation, if any, that the declaration of the boxed class gives it.
   *
   * <p>Subclasses should override {@link #getBoxedAnnotations} rather than this method.
   *
   * @param type the primitive type
   * @return the boxed declared type of the passed primitive type
   */
  public AnnotatedDeclaredType getBoxedType(AnnotatedPrimitiveType type) {
    TypeElement typeElt = types.boxedClass(type.getUnderlyingType());
    AnnotatedDeclaredType dt = fromElement(typeElt).asUse();
    // In each hierarchy, an annotation that `getBoxedAnnotations` returns replaces the annotation
    // that `fromElement` gave the boxed type.
    AnnotationMirrorSet declaredAnnos = new AnnotationMirrorSet(dt.getPrimaryAnnotations());
    dt.clearPrimaryAnnotations();
    dt.addAnnotations(getBoxedAnnotations(type.getPrimaryAnnotations(), type.getKind()));
    dt.addMissingAnnotations(declaredAnnos);
    return dt;
  }

  /**
   * Returns the annotated boxed type that results from assigning a value of type {@code type} to a
   * variable of type {@code targetType}. If {@code targetType} is a boxed {@code byte}, {@code
   * short}, or {@code char} whose primitive type differs from {@code type}, then the assignment
   * narrows the value before boxing it, as in {@code Byte b = 1;} (JLS 5.2).
   *
   * <p>Subclasses should override {@link #getNarrowedAnnotations} and {@link #getBoxedAnnotations}
   * rather than this method.
   *
   * @param type the primitive type of a value
   * @param targetType the type of the variable that the value is assigned to; not a primitive type
   * @return the boxed type of the value, after narrowing the value if necessary
   */
  public final AnnotatedDeclaredType getBoxedType(
      AnnotatedPrimitiveType type, TypeMirror targetType) {
    AnnotatedPrimitiveType narrowedType = type;
    if (TypesUtils.isBoxedPrimitive(targetType)) {
      TypeMirror unboxedTarget = types.unboxedType(targetType);
      if (unboxedTarget.getKind() != type.getKind()
          && TypesUtils.canBeNarrowingPrimitiveConversion(unboxedTarget, types)) {
        narrowedType = getNarrowedPrimitive(type, unboxedTarget);
      }
    }
    return getBoxedType(narrowedType);
  }

  /**
   * Returns annotations for the boxed primitive type of {@code primitiveKind}, for a boxing
   * conversion (JLS 5.1.7). The implementation copies or adapts them from {@code annos}. For
   * example, for boxing an {@code int}, the Interning Checker returns {@code @UnknownInterned},
   * because a boxed {@code Integer} need not be interned.
   *
   * <p>In the {@code AnnotatedTypeFactory} implementation, the result is {@code annos}.
   *
   * <p>An override must not side-effect {@code annos}, which might be unmodifiable or might be
   * owned by an abstract value. To return different annotations, copy {@code annos} first.
   *
   * <p>{@code annos} might instead be the annotations of a boxed primitive, such as those of the
   * declared return type of the boxing method {@code Integer.valueOf(int)}. At a boxing conversion,
   * dataflow adapts three values: the value being boxed, the declared return type, and the store's
   * value for the boxing call (which has the same key in the store as an explicit call such as
   * {@code Integer.valueOf(x)}). Dataflow first takes the more specific of the adapted declared
   * return type and the adapted store value (in each hierarchy where they are incomparable, the
   * adapted declared return type), and then the more specific of that and the adapted value being
   * boxed (in each hierarchy where they are incomparable, the adapted value being boxed). So, a
   * qualifier on the declared return type or in the store that this method preserves can still win,
   * if it is more specific than the qualifier that this method gives the value being boxed.
   *
   * <p>This method may omit a qualifier hierarchy from its result. In each hierarchy that it omits,
   * dataflow gives the adapted declared return type and the adapted store value the qualifier, if
   * any, of the call's unadapted value (the more specific of the declared return type and the
   * store's value). It gives the adapted value being boxed the qualifier of the result of the first
   * comparison above if that result exists, and otherwise the qualifier of the call's unadapted
   * value. For example, if this method maps the declared return type's {@code @A} to {@code @B} but
   * omits that hierarchy for the value being boxed, then the adapted value being boxed gets
   * {@code @B}, not {@code @A}. Dataflow also limits and compares the adapted values as described
   * below. So, omitting a hierarchy does not necessarily omit a qualifier in that hierarchy from
   * the result of the boxing conversion.
   *
   * <p>Dataflow limits each adapted value to the qualifier upper bound of the boxed primitive type
   * before comparing them (see {@link QualifierUpperBounds#limitToBound}), so the result might
   * differ from what this method returns.
   *
   * <p>At the boxing of an enhanced for loop's element, as in {@code for (Integer x : anIntArray)},
   * dataflow adapts the element instead of the declared return type, and uses the declared return
   * type only in a hierarchy that this method omits and for which the store has no value.
   *
   * <p>An override must accept annotations that are valid on the boxed primitive of {@code
   * primitiveKind}, not just annotations that are valid on {@code primitiveKind}.
   *
   * @param annos annotations to box, usually from a primitive of type {@code primitiveKind}; this
   *     method does not side-effect {@code annos}
   * @param primitiveKind a primitive type to box, such as {@code int}
   * @return result of converting {@code annos} from {@code primitiveKind} to its boxed primitive,
   *     such as {@code Integer}
   */
  public AnnotationMirrorSet getBoxedAnnotations(
      AnnotationMirrorSet annos, TypeKind primitiveKind) {
    return annos;
  }

  /**
   * Returns a primitive type: either the argument, or the result of unboxing it (which might affect
   * its annotations).
   *
   * <p>Subclasses should override {@link #getUnboxedAnnotations} rather than this method.
   *
   * @param type a type: a primitive, or a type to which unboxing conversion applies (see {@link
   *     TypesUtils#boxedPrimitiveForUnboxing})
   * @return the unboxed variant of the type
   */
  public final AnnotatedPrimitiveType applyUnboxing(AnnotatedTypeMirror type) {
    TypeMirror underlying = type.getUnderlyingType();
    if (TypesUtils.isPrimitive(underlying)) {
      return (AnnotatedPrimitiveType) type;
    }
    TypeMirror boxedUnderlying = TypesUtils.boxedPrimitiveForUnboxing(underlying, types);
    if (boxedUnderlying == null) {
      throw new BugInCF("Bad argument to applyUnboxing: " + type);
    }
    AnnotatedDeclaredType boxed;
    if (type.getKind() == TypeKind.DECLARED) {
      boxed = (AnnotatedDeclaredType) type;
    } else {
      // A type variable or intersection type: unbox its boxed primitive, which has the type's
      // effective annotations.
      boxed = (AnnotatedDeclaredType) AnnotatedTypeMirror.createType(boxedUnderlying, this, false);
      boxed.addAnnotations(type.getAnnotations());
    }
    return getUnboxedType(boxed);
  }

  /**
   * Returns the annotated primitive type of the given declared type if it is a boxed declared type.
   * Otherwise, it throws an <i>IllegalArgumentException</i>.
   *
   * <p>In each hierarchy in which {@link #getUnboxedAnnotations} computes an annotation from the
   * primary annotations of the given type, the returned type has that annotation. In each other
   * hierarchy, the returned type has the annotation, if any, of the declared return type of the
   * unboxing method, such as {@code Integer.intValue()}.
   *
   * <p>Subclasses should override {@link #getUnboxedAnnotations} rather than this method.
   *
   * @param type the declared type
   * @return the unboxed primitive type
   * @throws IllegalArgumentException if the type given has no unbox conversion
   */
  public AnnotatedPrimitiveType getUnboxedType(AnnotatedDeclaredType type)
      throws IllegalArgumentException {
    PrimitiveType primitiveType = types.unboxedType(type.getUnderlyingType());
    AnnotatedPrimitiveType pt =
        (AnnotatedPrimitiveType) AnnotatedTypeMirror.createType(primitiveType, this, false);
    pt.addAnnotations(getUnboxedAnnotations(type.getPrimaryAnnotations(), primitiveType.getKind()));
    if (pt.getPrimaryAnnotations().size() < qualHierarchy.getTopAnnotations().size()) {
      // `getUnboxedAnnotations` omitted some hierarchy.
      ExecutableElement unboxingMethod =
          getUnboxingMethod((TypeElement) type.getUnderlyingType().asElement(), primitiveType);
      if (unboxingMethod != null) {
        pt.addMissingAnnotations(
            getAnnotatedType(unboxingMethod).getReturnType().getPrimaryAnnotations());
      }
    }
    return pt;
  }

  /**
   * Returns the unboxing method of the given boxed primitive class, such as {@code
   * Integer.intValue()}, or null if it has none.
   *
   * @param boxedClass a boxed primitive class, such as {@code Integer}
   * @param primitiveType the primitive type that {@code boxedClass} unboxes to, such as {@code int}
   * @return the unboxing method of {@code boxedClass}, or null if it has none
   */
  private static @Nullable ExecutableElement getUnboxingMethod(
      TypeElement boxedClass, PrimitiveType primitiveType) {
    String methodName = primitiveType + "Value";
    for (ExecutableElement method : ElementFilter.methodsIn(boxedClass.getEnclosedElements())) {
      if (method.getParameters().isEmpty() && method.getSimpleName().contentEquals(methodName)) {
        return method;
      }
    }
    return null;
  }

  /**
   * Returns annotations for the primitive type {@code primitiveKind}, for an unboxing conversion
   * (JLS 5.1.8). The implementation copies or adapts them from {@code annos}. For example, the
   * Interning Checker returns {@code @Interned}, because every primitive value is interned.
   *
   * <p>In the {@code AnnotatedTypeFactory} implementation, the result is {@code annos}.
   *
   * <p>An override must not side-effect {@code annos}, which might be unmodifiable or might be
   * owned by an abstract value. To return different annotations, copy {@code annos} first.
   *
   * <p>{@code annos} might instead be the annotations of a primitive value, such as those of the
   * declared return type of the unboxing method {@code Integer.intValue()}. At an unboxing
   * conversion, dataflow adapts three values: the receiver being unboxed, the declared return type,
   * and the store's value for the unboxing call (which has the same key in the store as an explicit
   * call such as {@code x.intValue()}). Dataflow first takes the more specific of the adapted
   * declared return type and the adapted store value (in each hierarchy where they are
   * incomparable, the adapted declared return type), and then the more specific of that and the
   * adapted receiver (in each hierarchy where they are incomparable, the adapted receiver). So, a
   * qualifier on the declared return type or in the store that this method preserves can still win,
   * if it is more specific than the qualifier that this method gives the receiver.
   *
   * <p>This method may omit a qualifier hierarchy from its result. In each hierarchy that it omits,
   * dataflow gives the adapted declared return type and the adapted store value the qualifier, if
   * any, of the call's unadapted value (the more specific of the declared return type and the
   * store's value). It gives the adapted receiver the qualifier of the result of the first
   * comparison above if that result exists, and otherwise the qualifier of the call's unadapted
   * value. For example, if this method maps the declared return type's {@code @A} to {@code @B} but
   * omits that hierarchy for the receiver, then the adapted receiver gets {@code @B}, not
   * {@code @A}. Dataflow also limits and compares the adapted values as described below. So,
   * omitting a hierarchy does not necessarily omit a qualifier in that hierarchy from the result of
   * the unboxing conversion.
   *
   * <p>Dataflow limits each adapted value to the qualifier upper bound of the primitive type before
   * comparing them (see {@link QualifierUpperBounds#limitToBound}), so the result might differ from
   * what this method returns. For example, the Lock Checker unboxes a {@code @GuardedBy("lock")}
   * value to a {@code @GuardedBy({}) int}, even if this method returns {@code @GuardedBy("lock")}.
   *
   * <p>At the unboxing of an enhanced for loop's element, as in {@code for (int x :
   * anIntegerArray)}, dataflow instead adapts the annotations of the element, and it does not adapt
   * the declared return type of the unboxing method or compare it by specificity with the adapted
   * element. Dataflow uses the declared return type only as a fallback: in a hierarchy in which
   * this method returns no qualifier and neither the element nor the store has a qualifier (as when
   * the element's type is a type variable), the result has the qualifier of the declared return
   * type.
   *
   * <p>By contrast, {@link #getUnboxedType} does not compare qualifiers within a hierarchy: in each
   * hierarchy for which this method returns an annotation for the receiver, {@link #getUnboxedType}
   * uses that annotation, and it uses the declared return type only in a hierarchy that this method
   * omits. So, {@link #getUnboxedType} and dataflow can differ when this method maps the receiver's
   * qualifier to a supertype of a qualifier that it preserves on the declared return type.
   *
   * <p>An override must accept annotations that are valid on {@code primitiveKind}, not just
   * annotations that are valid on a boxed primitive.
   *
   * @param annos annotations to unbox, usually from a boxed primitive such as {@code Integer}; this
   *     method does not side-effect {@code annos}
   * @param primitiveKind the primitive type that the boxed primitive unboxes to, such as {@code
   *     int}
   * @return result of converting {@code annos} from the boxed primitive to {@code primitiveKind}
   */
  public AnnotationMirrorSet getUnboxedAnnotations(
      AnnotationMirrorSet annos, TypeKind primitiveKind) {
    return annos;
  }

  /**
   * Returns AnnotatedDeclaredType with underlying type String and annotations copied from type.
   * Subclasses can change the annotations.
   *
   * @param type type to convert to String
   * @return AnnotatedTypeMirror that results from converting type to a String type
   */
  // TODO: Test that this is called in all the correct locations
  // See Issue #715
  // https://github.com/typetools/checker-framework/issues/715
  public AnnotatedDeclaredType getStringType(AnnotatedTypeMirror type) {
    TypeMirror stringTypeMirror = TypesUtils.typeFromClass(String.class, types, elements);
    AnnotatedDeclaredType stringATM =
        (AnnotatedDeclaredType)
            AnnotatedTypeMirror.createType(stringTypeMirror, this, type.isDeclaration());
    stringATM.addAnnotations(type.getAnnotations());
    return stringATM;
  }

  /**
   * Returns {@code exprType} converted by a widening or narrowing primitive conversion to the
   * underlying type of {@code widenedType}, after unboxing {@code exprType} if needed, or {@code
   * exprType} if no such conversion applies.
   *
   * <p>If {@code widenedType} is a numeric primitive, this method first unboxes {@code exprType} if
   * unboxing conversion applies to it (see {@link TypesUtils#boxedPrimitiveForUnboxing}), as for
   * {@code Integer} or {@code T extends Integer}. Then it widens or narrows the primitive to the
   * kind of {@code widenedType}.
   *
   * <p>Subclasses should override {@link #getWidenedAnnotations}, {@link #getNarrowedAnnotations},
   * and {@link #getUnboxedType} rather than this method.
   *
   * @param exprType type to possibly widen or narrow
   * @param widenedType type to possibly widen or narrow to; its annotations are ignored
   * @return if {@code widenedType} is a numeric primitive and {@code exprType} is a numeric
   *     primitive or unboxes to one, the result of converting {@code exprType} to the underlying
   *     type of {@code widenedType}; otherwise {@code exprType}
   */
  public final AnnotatedTypeMirror getWidenedType(
      AnnotatedTypeMirror exprType, AnnotatedTypeMirror widenedType) {
    TypeKind exprKind = exprType.getKind();
    TypeKind widenedKind = widenedType.getKind();

    if (!TypeKindUtils.isNumericPrimitive(widenedKind)) {
      // The target type is not a numeric primitive, so primitive widening is not applicable.
      return exprType;
    }

    AnnotatedPrimitiveType exprPrimitiveType;
    if (TypeKindUtils.isNumericPrimitive(exprKind)) {
      exprPrimitiveType = (AnnotatedPrimitiveType) exprType;
    } else if (TypesUtils.isNumericAfterUnboxing(exprType.getUnderlyingType(), types)) {
      exprPrimitiveType = applyUnboxing(exprType);
    } else {
      return exprType;
    }

    return switch (TypeKindUtils.getPrimitiveConversionKind(
        exprPrimitiveType.getKind(), widenedType.getKind())) {
      case WIDENING -> getWidenedPrimitive(exprPrimitiveType, widenedType.getUnderlyingType());
      case NARROWING -> getNarrowedPrimitive(exprPrimitiveType, widenedType.getUnderlyingType());
      case SAME -> exprPrimitiveType;
      default -> throw new BugInCF("unhandled PrimitiveConversionKind");
    };
  }

  /**
   * Returns the type with qualifiers {@code exprAnnos} and underlying type {@code exprTypeMirror},
   * converted by a widening or narrowing primitive conversion to the underlying type of {@code
   * widenedType}, as {@link #getWidenedType(AnnotatedTypeMirror, AnnotatedTypeMirror)} does. This
   * method unboxes the type if needed.
   *
   * <p>Subclasses should override {@link #getWidenedAnnotations}, {@link #getNarrowedAnnotations},
   * and {@link #getUnboxedType} rather than this method.
   *
   * @param exprAnnos annotations to possibly widen or narrow
   * @param exprTypeMirror type to possibly widen or narrow
   * @param widenedType type to possibly widen or narrow to; its annotations are ignored
   * @return if {@code widenedType} is a numeric primitive and {@code exprTypeMirror} is a numeric
   *     primitive or unboxes to one, the result of converting the type to the underlying type of
   *     {@code widenedType}; otherwise the type with qualifiers {@code exprAnnos} and underlying
   *     type {@code exprTypeMirror}
   */
  public final AnnotatedTypeMirror getWidenedType(
      AnnotationMirrorSet exprAnnos, TypeMirror exprTypeMirror, AnnotatedTypeMirror widenedType) {
    AnnotatedTypeMirror exprType = toAnnotatedType(exprTypeMirror, false);
    exprType.replaceAnnotations(exprAnnos);
    return getWidenedType(exprType, widenedType);
  }

  /**
   * Returns an AnnotatedPrimitiveType with underlying type {@code widenedTypeMirror} and with
   * annotations copied or adapted from {@code type}.
   *
   * @param type a primitive type to widen
   * @param widenedTypeMirror underlying type for the returned type mirror; a primitive type
   * @return result of converting {@code type} to {@code widenedTypeMirror}
   */
  private AnnotatedPrimitiveType getWidenedPrimitive(
      AnnotatedPrimitiveType type, TypeMirror widenedTypeMirror) {
    AnnotatedPrimitiveType result =
        (AnnotatedPrimitiveType)
            AnnotatedTypeMirror.createType(widenedTypeMirror, this, type.isDeclaration());
    result.addAnnotations(
        getWidenedAnnotations(type.getPrimaryAnnotations(), type.getKind(), result.getKind()));
    return result;
  }

  /**
   * Returns annotations applicable to type {@code narrowedTypeKind} that are copied or adapted from
   * {@code annos}.
   *
   * @param annos annotations to narrow, from a primitive or boxed primitive
   * @param typeKind primitive type to narrow
   * @param narrowedTypeKind target for the returned annotations; a primitive type that is narrower
   *     than {@code typeKind} (in the sense of JLS 5.1.3), or {@code char} when {@code typeKind} is
   *     {@code byte} (a widening and narrowing primitive conversion, JLS 5.1.4)
   * @return result of converting {@code annos} from {@code typeKind} to {@code narrowedTypeKind}
   */
  public AnnotationMirrorSet getNarrowedAnnotations(
      AnnotationMirrorSet annos, TypeKind typeKind, TypeKind narrowedTypeKind) {
    return annos;
  }

  /**
   * Returns annotations applicable to type {@code widenedTypeKind} that are copied or adapted from
   * {@code annos}.
   *
   * @param annos annotations to widen, from a primitive or boxed primitive
   * @param typeKind primitive type to widen
   * @param widenedTypeKind target for the returned annotations; a primitive type that is wider than
   *     {@code typeKind} (in the sense of JLS 5.1.2)
   * @return result of converting {@code annos} from {@code typeKind} to {@code widenedTypeKind}
   */
  public AnnotationMirrorSet getWidenedAnnotations(
      AnnotationMirrorSet annos, TypeKind typeKind, TypeKind widenedTypeKind) {
    return annos;
  }

  /**
   * The types of the two arguments to a binary operation.
   *
   * @param left the type of the left argument
   * @param right the type of the right argument
   */
  public record BinaryArgTypes(AnnotatedTypeMirror left, AnnotatedTypeMirror right) {}

  /**
   * Returns the types of the two arguments to the BinaryTree, accounting for unboxing and widening
   * if applicable.
   *
   * @param tree a binary tree
   * @return the types of the two arguments
   * @see #binaryTreeArgTypes(Tree.Kind, AnnotatedTypeMirror, AnnotatedTypeMirror)
   */
  public BinaryArgTypes binaryTreeArgTypes(BinaryTree tree) {
    return binaryTreeArgTypes(
        tree.getKind(),
        getAnnotatedType(tree.getLeftOperand()),
        getAnnotatedType(tree.getRightOperand()));
  }

  /**
   * Returns the types of the two arguments to the CompoundAssignmentTree, accounting for unboxing
   * and widening if applicable.
   *
   * @param tree a compound assignment tree
   * @return the types of the two arguments
   * @see #binaryTreeArgTypes(Tree.Kind, AnnotatedTypeMirror, AnnotatedTypeMirror)
   */
  public BinaryArgTypes compoundAssignmentTreeArgTypes(CompoundAssignmentTree tree) {
    return binaryTreeArgTypes(
        tree.getKind(),
        getAnnotatedType(tree.getVariable()),
        getAnnotatedType(tree.getExpression()));
  }

  /**
   * Returns the types of the two arguments to the given binary operation, accounting for unboxing
   * and widening if applicable. The conversions depend on the operator:
   *
   * <ul>
   *   <li>A shift operation applies unary numeric promotion (JLS 5.6) to each operand separately
   *       (JLS 15.19). For example, the operands of {@code i << 1L} have types {@code int} and
   *       {@code long}, if {@code i} has type {@code int} or {@code Integer}.
   *   <li>An {@code ==} or {@code !=} whose operands both have reference types, such as {@code
   *       Integer}, compares references (JLS 15.21.3) and does not convert its operands.
   *   <li>Any other operation applies binary numeric promotion (JLS 5.6) if both operands are
   *       numeric primitives or unbox to numeric primitives: it unboxes each operand to which
   *       unboxing conversion applies (see {@link TypesUtils#boxedPrimitiveForUnboxing}), such as
   *       one of type {@code Character} or {@code T extends Integer}, and widens both operands to a
   *       common primitive type.
   *   <li>Any other operation whose operands both are {@code boolean} or unbox to {@code boolean},
   *       such as {@code b == p} or {@code b & p} for {@code Boolean b} and {@code boolean p},
   *       unboxes each operand (JLS 15.21.2, 15.22.2, 15.23, 15.24).
   * </ul>
   *
   * Operands to which no promotion applies are returned unchanged.
   *
   * @param operator the operator of a binary operation or compound assignment
   * @param left the type of the operation's left argument
   * @param right the type of the operation's right argument
   * @return the types of the two arguments
   */
  public BinaryArgTypes binaryTreeArgTypes(
      Tree.Kind operator, AnnotatedTypeMirror left, AnnotatedTypeMirror right) {
    switch (operator) {
      case LEFT_SHIFT,
          RIGHT_SHIFT,
          UNSIGNED_RIGHT_SHIFT,
          LEFT_SHIFT_ASSIGNMENT,
          RIGHT_SHIFT_ASSIGNMENT,
          UNSIGNED_RIGHT_SHIFT_ASSIGNMENT -> {
        return new BinaryArgTypes(unaryNumericPromotion(left), unaryNumericPromotion(right));
      }
      case EQUAL_TO, NOT_EQUAL_TO -> {
        if (!left.getKind().isPrimitive() && !right.getKind().isPrimitive()) {
          return new BinaryArgTypes(left, right);
        }
      }
      default -> {}
    }
    TypeKind promotedKind =
        TypeKindUtils.widenedNumericType(numericTypeKind(left), numericTypeKind(right));
    if (!TypeKindUtils.isNumericPrimitive(promotedKind)) {
      if (TypesUtils.isBooleanAfterUnboxing(left.getUnderlyingType(), types)
          && TypesUtils.isBooleanAfterUnboxing(right.getUnderlyingType(), types)) {
        // A boolean equality (JLS 15.21.2), logical (JLS 15.22.2), or conditional (JLS 15.23,
        // 15.24) operation unboxes each operand.  Reference equality of two boxed operands was
        // handled above.
        return new BinaryArgTypes(applyUnboxing(left), applyUnboxing(right));
      }
      return new BinaryArgTypes(left, right);
    }
    return new BinaryArgTypes(
        promoteNumeric(left, promotedKind), promoteNumeric(right, promotedKind));
  }

  /**
   * Returns the primitive kind of the given type if it is a numeric primitive or unboxing
   * conversion (see {@link TypesUtils#boxedPrimitiveForUnboxing}) converts it to a numeric
   * primitive. Returns {@code NONE} if {@code type} is not a numeric primitive and does not unbox
   * to one.
   *
   * @param type a type, such as {@code int}, {@code Integer}, or {@code T extends Integer}
   * @return the numeric primitive kind of {@code type}, such as {@code INT}, or {@code NONE}
   */
  private TypeKind numericTypeKind(AnnotatedTypeMirror type) {
    TypeKind kind = TypesUtils.unboxedTypeOrSelf(type.getUnderlyingType(), types).getKind();
    return TypeKindUtils.isNumericPrimitive(kind) ? kind : TypeKind.NONE;
  }

  /**
   * Returns the type of the given operand after unary numeric promotion (JLS 5.6), or the operand's
   * type unchanged if unary numeric promotion does not apply to it. For example, unary numeric
   * promotion unboxes a {@code Character} operand and widens it to {@code int}.
   *
   * @param type the type of an operand, such as the left operand of a shift
   * @return the type of the operand after unary numeric promotion
   */
  public AnnotatedTypeMirror unaryNumericPromotion(AnnotatedTypeMirror type) {
    // Unary numeric promotion is binary numeric promotion with an int operand.
    TypeKind promotedKind = TypeKindUtils.widenedNumericType(numericTypeKind(type), TypeKind.INT);
    return TypeKindUtils.isNumericPrimitive(promotedKind)
        ? promoteNumeric(type, promotedKind)
        : type;
  }

  /**
   * Returns the type of the given operand after unboxing it (if it is not primitive) and widening
   * it to the given primitive kind (if it is narrower).
   *
   * @param type the type of an operand; a numeric primitive, or a type that unboxes to one
   * @param promotedKind a numeric primitive kind that is at least as wide as {@code type}
   * @return the type of the operand after unboxing and widening
   */
  private AnnotatedPrimitiveType promoteNumeric(AnnotatedTypeMirror type, TypeKind promotedKind) {
    AnnotatedPrimitiveType unboxed = applyUnboxing(type);
    return unboxed.getKind() == promotedKind
        ? unboxed
        : getWidenedPrimitive(unboxed, types.getPrimitiveType(promotedKind));
  }

  /**
   * Returns an AnnotatedPrimitiveType with underlying type {@code narrowedTypeMirror} and with
   * annotations that {@link #getNarrowedAnnotations} copies or adapts from {@code type}.
   *
   * <p>Subclasses should override {@link #getNarrowedAnnotations} rather than this method.
   *
   * @param type type to narrow
   * @param narrowedTypeMirror underlying type for the returned type mirror
   * @return result of converting {@code type} to {@code narrowedTypeMirror}
   */
  public AnnotatedPrimitiveType getNarrowedPrimitive(
      AnnotatedPrimitiveType type, TypeMirror narrowedTypeMirror) {
    AnnotatedPrimitiveType narrowed =
        (AnnotatedPrimitiveType)
            AnnotatedTypeMirror.createType(narrowedTypeMirror, this, type.isDeclaration());
    narrowed.addAnnotations(
        getNarrowedAnnotations(type.getPrimaryAnnotations(), type.getKind(), narrowed.getKind()));
    return narrowed;
  }

  // **********************************************************************
  // random methods wrapping #getAnnotatedType(Tree) and #fromElement(Tree)
  // with appropriate casts to reduce casts on the client side
  // **********************************************************************

  /**
   * See {@link #getAnnotatedType(Tree)}.
   *
   * @see #getAnnotatedType(Tree)
   */
  public final AnnotatedDeclaredType getAnnotatedType(ClassTree tree) {
    return (AnnotatedDeclaredType) getAnnotatedType((Tree) tree);
  }

  /**
   * See {@link #getAnnotatedType(Tree)}.
   *
   * @see #getAnnotatedType(Tree)
   */
  public final AnnotatedDeclaredType getAnnotatedType(NewClassTree tree) {
    return (AnnotatedDeclaredType) getAnnotatedType((Tree) tree);
  }

  /**
   * See {@link #getAnnotatedType(Tree)}.
   *
   * @see #getAnnotatedType(Tree)
   */
  public final AnnotatedArrayType getAnnotatedType(NewArrayTree tree) {
    return (AnnotatedArrayType) getAnnotatedType((Tree) tree);
  }

  /**
   * See {@link #getAnnotatedType(Tree)}.
   *
   * @see #getAnnotatedType(Tree)
   */
  public final AnnotatedExecutableType getAnnotatedType(MethodTree tree) {
    return (AnnotatedExecutableType) getAnnotatedType((Tree) tree);
  }

  /**
   * See {@link #getAnnotatedType(Element)}.
   *
   * @see #getAnnotatedType(Element)
   */
  public final AnnotatedDeclaredType getAnnotatedType(TypeElement elt) {
    return (AnnotatedDeclaredType) getAnnotatedType((Element) elt);
  }

  /**
   * See {@link #getAnnotatedType(Element)}.
   *
   * @see #getAnnotatedType(Element)
   */
  public final AnnotatedExecutableType getAnnotatedType(ExecutableElement elt) {
    return (AnnotatedExecutableType) getAnnotatedType((Element) elt);
  }

  /**
   * See {@link #fromElement(Element)}.
   *
   * @see #fromElement(Element)
   */
  public final AnnotatedDeclaredType fromElement(TypeElement elt) {
    return (AnnotatedDeclaredType) fromElement((Element) elt);
  }

  /**
   * See {@link #fromElement(Element)}.
   *
   * @see #fromElement(Element)
   */
  public final AnnotatedExecutableType fromElement(ExecutableElement elt) {
    return (AnnotatedExecutableType) fromElement((Element) elt);
  }

  // **********************************************************************
  // Helper methods for this classes
  // **********************************************************************

  /**
   * Returns true if the given annotation is a part of the type system under which this type factory
   * operates.
   *
   * @param a any annotation
   * @return true if that annotation is part of the type system under which this type factory
   *     operates, false otherwise
   */
  public boolean isSupportedQualifier(AnnotationMirror a) {
    return isSupportedQualifier(AnnotationUtils.annotationName(a));
  }

  /**
   * Returns true if the given class is a part of the type system under which this type factory
   * operates.
   *
   * @param clazz annotation class
   * @return true if that class is a type qualifier in the type system under which this type factory
   *     operates, false otherwise
   */
  public boolean isSupportedQualifier(Class<? extends Annotation> clazz) {
    return getSupportedTypeQualifiers().contains(clazz);
  }

  /**
   * Returns true if the given class name is a part of the type system under which this type factory
   * operates.
   *
   * @param className fully-qualified annotation class name
   * @return true if that class name is a type qualifier in the type system under which this type
   *     factory operates, false otherwise
   */
  public boolean isSupportedQualifier(String className) {
    return getSupportedTypeQualifierNames().contains(className);
  }

  /**
   * Adds the annotation {@code aliasClass} as an alias for the canonical annotation {@code
   * canonicalAnno} that will be used by the Checker Framework in the alias's place.
   *
   * <p>By specifying the alias/canonical relationship using this method, the elements of the alias
   * are not preserved when the canonical annotation to use is constructed from the alias. If you
   * want the elements to be copied over as well, use {@link #addAliasedTypeAnnotation(Class, Class,
   * boolean, String...)}.
   *
   * <p>This method must be called before {@link #postInit}.
   *
   * @param aliasClass the class of the aliased annotation
   * @param canonicalAnno the canonical annotation
   */
  protected void addAliasedTypeAnnotation(Class<?> aliasClass, AnnotationMirror canonicalAnno) {
    if (getSupportedTypeQualifiers().contains(aliasClass)) {
      throw new BugInCF(
          "AnnotatedTypeFactory: alias %s should not be in type hierarchy for %s",
          aliasClass, this.getClass().getSimpleName());
    }
    addAliasedTypeAnnotation(aliasClass.getCanonicalName(), canonicalAnno);
  }

  /**
   * Adds the annotation, whose fully-qualified name is given by {@code aliasName}, as an alias for
   * the canonical annotation {@code canonicalAnno} that will be used by the Checker Framework in
   * the alias's place.
   *
   * <p>Use this method if the alias class is not necessarily on the classpath at Checker Framework
   * compile and run time. Otherwise, use {@link #addAliasedTypeAnnotation(Class, AnnotationMirror)}
   * which prevents the possibility of a typo in the class name.
   *
   * @param aliasName the canonical name of the aliased annotation
   * @param canonicalAnno the canonical annotation
   */
  // aliasName is annotated as @FullyQualifiedName because there is no way to confirm that the
  // name of an external annotation is a canonical name.
  protected void addAliasedTypeAnnotation(
      @FullyQualifiedName String aliasName, AnnotationMirror canonicalAnno) {

    aliases.put(aliasName, new Alias(aliasName, canonicalAnno, false, null, null));
  }

  /**
   * Adds the annotation {@code aliasClass} as an alias for the canonical annotation {@code
   * canonicalClass} that will be used by the Checker Framework in the alias's place.
   *
   * <p>You can specify the copyElements flag to indicate whether you want the elements of the alias
   * to be copied over when the canonical annotation is constructed as a copy of {@code
   * canonicalClass}. Be careful that the framework will try to copy the elements by name matching,
   * so make sure that names and types of the elements to be copied over are exactly the same as the
   * ones in the canonical annotation. Otherwise, a 'Couldn't find element in annotation' error is
   * raised.
   *
   * <p>To facilitate the cases where some of the elements are ignored on purpose when constructing
   * the canonical annotation, this method also provides a varargs {@code ignorableElements} for you
   * to explicitly specify the ignoring rules. For example, {@code
   * org.checkerframework.checker.index.qual.IndexFor} is an alias of {@code
   * org.checkerframework.checker.index.qual.NonNegative}, but the element "value" of
   * {@code @IndexFor} should be ignored when constructing {@code @NonNegative}. In the cases where
   * all elements are ignored, we can simply use {@link #addAliasedTypeAnnotation(Class,
   * AnnotationMirror)} instead.
   *
   * @param aliasClass the class of the aliased annotation
   * @param canonicalClass the class of the canonical annotation
   * @param copyElements true if you want to copy the elements over when getting the alias from the
   *     canonical annotation
   * @param ignorableElements a list of elements that can be safely dropped when the elements are
   *     being copied over
   */
  protected void addAliasedTypeAnnotation(
      Class<?> aliasClass,
      Class<?> canonicalClass,
      boolean copyElements,
      String... ignorableElements) {
    if (getSupportedTypeQualifiers().contains(aliasClass)) {
      throw new BugInCF(
          "AnnotatedTypeFactory: alias %s should not be in type hierarchy for %s",
          aliasClass, this.getClass().getSimpleName());
    }
    addAliasedTypeAnnotation(
        aliasClass.getCanonicalName(), canonicalClass, copyElements, ignorableElements);
  }

  /**
   * Adds the annotation, whose fully-qualified name is given by {@code aliasName}, as an alias for
   * the canonical annotation {@code canonicalAnno} that will be used by the Checker Framework in
   * the alias's place.
   *
   * <p>Use this method if the alias class is not necessarily on the classpath at Checker Framework
   * compile and run time. Otherwise, use {@link #addAliasedTypeAnnotation(Class, Class, boolean,
   * String[])} which prevents the possibility of a typo in the class name.
   *
   * @param aliasName the canonical name of the aliased class
   * @param canonicalAnno the canonical annotation
   * @param copyElements true if we want to copy the elements over when getting the alias from the
   *     canonical annotation
   * @param ignorableElements a list of elements that can be safely dropped when the elements are
   *     being copied over
   */
  // aliasName is annotated as @FullyQualifiedName because there is no way to confirm that the
  // name of an external annotation is a canonical name.
  protected void addAliasedTypeAnnotation(
      @FullyQualifiedName String aliasName,
      Class<?> canonicalAnno,
      boolean copyElements,
      String... ignorableElements) {
    // The copyElements argument disambiguates overloading.
    if (!copyElements) {
      throw new BugInCF("Do not call with false");
    }
    aliases.put(
        aliasName,
        new Alias(
            aliasName, null, copyElements, canonicalAnno.getCanonicalName(), ignorableElements));
  }

  /**
   * Returns the canonical annotation for the passed annotation. Might return its argument.
   *
   * <p>This method {@code canonicalAnnotation} is called by {@link
   * AnnotatedTypeMirror#addAnnotation}, so it is called for every annotation added to a type.
   *
   * <p>This implementation handles the case when the passed annotation is an alias of another
   * annotation, and it calls {@link QualifierHierarchy#canonicalize} on supported qualifiers.
   * Subclasses can do additional work.
   *
   * @param a the qualifier to canonicalize
   * @return the canonical annotation, which might be the given annotation
   */
  public AnnotationMirror canonicalAnnotation(AnnotationMirror a) {
    TypeElement elem = (TypeElement) a.getAnnotationType().asElement();
    String qualName = elem.getQualifiedName().toString();
    Alias alias = aliases.get(qualName);
    AnnotationMirror result;
    if (alias == null) {
      result = a;
    } else if (alias.copyElements) {
      AnnotationBuilder builder = new AnnotationBuilder(processingEnv, alias.canonicalName);
      builder.copyElementValuesFromAnnotation(a, alias.ignorableElements);
      result = builder.build();
    } else {
      result = alias.canonical;
    }
    if (isSupportedQualifier(result)) {
      result = qualHierarchy.canonicalize(result);
    }
    return result;
  }

  /**
   * Returns the canonical annotation for the passed annotation, when applied to the given type.
   * Might return its argument.
   *
   * <p>This method {@code canonicalAnnotation} is called by {@link
   * AnnotatedTypeMirror#addAnnotation}, so it is called for every annotation added to a type.
   *
   * <p>This implementation handles the case when the passed annotation is an alias of another
   * annotation. Subclasses can do additional work.
   *
   * <p>If the canonicalization does not depend on the {@code TypeMirror}, then you can override
   * {@link #canonicalAnnotation(AnnotationMirror)} instead.
   *
   * @param a the qualifier to canonicalize
   * @param tm the type the qualifier is applied to, or null
   * @return the canonical annotation, which might be the given annotation
   */
  public AnnotationMirror canonicalAnnotation(AnnotationMirror a, @Nullable TypeMirror tm) {
    return canonicalAnnotation(a);
  }

  /**
   * Returns true if the given annotation class is an alias for some other annotation.
   *
   * @param annoClass an annotation class
   * @return true if the given annotation class is an alias for some other annotation
   */
  protected boolean isAliasedTypeAnnotation(Class<?> annoClass) {
    return aliases.containsKey(annoClass.getCanonicalName());
  }

  /**
   * Adds the annotation {@code alias} as an alias for the declaration annotation {@code
   * annotation}, where the annotation mirror {@code annotationToUse} will be used instead. If
   * multiple calls are made with the same {@code annotation}, then the {@code annotationToUse} must
   * be the same.
   *
   * <p>The point of {@code annotationToUse} is that it can include elements/fields.
   *
   * @param alias the class of the alias annotation
   * @param annotationClass the class of the canonical annotation
   * @param annotationToUse the annotation mirror to use
   */
  protected void addAliasedDeclAnnotation(
      Class<? extends Annotation> alias,
      Class<? extends Annotation> annotationClass,
      AnnotationMirror annotationToUse) {
    DeclAliasInfo declAlias = declAliases.get(annotationClass);
    if (declAlias != null) {
      if (!AnnotationUtils.areSame(annotationToUse, declAlias.annotationToUse())) {
        throw new BugInCF(
            "annotationToUse should be the same: %s %s",
            declAlias.annotationToUse(), annotationToUse);
      }
    } else {
      declAlias = new DeclAliasInfo(annotationToUse, new HashSet<>());
      declAliases.put(annotationClass, declAlias);
    }
    declAlias.aliases().add(alias);
  }

  /**
   * Adds the annotation {@code annotation} to the set of declaration annotations that should be
   * inherited. A declaration annotation will be inherited if it is in this set, or if it has the
   * meta-annotation @InheritedAnnotation. The meta-annotation @InheritedAnnotation should be used
   * instead of this method, if possible.
   */
  protected void addInheritedAnnotation(AnnotationMirror annotation) {
    inheritedAnnotations.add(annotation);
  }

  /**
   * A convenience method that converts a {@link TypeMirror} to an empty {@link AnnotatedTypeMirror}
   * using {@link AnnotatedTypeMirror#createType}.
   *
   * @param t the {@link TypeMirror}
   * @param declaration true if the result should be marked as a type declaration
   * @return an {@link AnnotatedTypeMirror} that has {@code t} as its underlying type
   */
  protected final AnnotatedTypeMirror toAnnotatedType(TypeMirror t, boolean declaration) {
    return AnnotatedTypeMirror.createType(t, this, declaration);
  }

  /**
   * Determines an empty annotated type of the given tree. In other words, finds the {@link
   * TypeMirror} for the tree and converts that into an {@link AnnotatedTypeMirror}, but does not
   * add any annotations to the result.
   *
   * <p>Most users will want to use {@link #getAnnotatedType(Tree)} instead; this method is mostly
   * for internal use.
   *
   * @param tree the tree to analyze
   * @return the type of {@code tree}, without any annotations
   */
  protected final AnnotatedTypeMirror type(Tree tree) {
    boolean isDeclaration = TreeUtils.isClassTree(tree);

    // Attempt to obtain the type via JCTree.
    if (TreeUtils.typeOf(tree) != null) {
      AnnotatedTypeMirror result = toAnnotatedType(TreeUtils.typeOf(tree), isDeclaration);
      return result;
    }

    // Attempt to obtain the type via TreePath (slower).
    TreePath path = this.getPath(tree);
    assert path != null
        : "No path or type in tree: " + tree + " [" + tree.getClass().getSimpleName() + "]";

    TypeMirror t = trees.getTypeMirror(path);
    assert validType(t) : "Invalid type " + t + " for tree " + t;

    AnnotatedTypeMirror result = toAnnotatedType(t, isDeclaration);
    return result;
  }

  /**
   * Gets the declaration tree for the element, if the source is available.
   *
   * <p>TODO: would be nice to move this to InternalUtils/TreeUtils.
   *
   * @param elt an element
   * @return the tree declaration of the element if found
   */
  public final @Nullable Tree declarationFromElement(Element elt) {
    // if root is null, we cannot find any declaration
    if (root == null) {
      return null;
    }
    if (shouldCache && elementToTreeCache.containsKey(elt)) {
      return elementToTreeCache.get(elt);
    }

    // Check for new declarations, outside of the AST.
    if (elt instanceof DetachedVarSymbol dvs) {
      return dvs.getDeclaration();
    }

    // Prevent calling declarationFor on elements we know we don't have the tree for.
    // TODO: handle type parameter declarations?
    Tree fromElt =
        switch (elt.getKind()) {
          case CLASS,
              RECORD,
              ENUM,
              INTERFACE,
              ANNOTATION_TYPE,
              FIELD,
              ENUM_CONSTANT,
              METHOD,
              CONSTRUCTOR ->
              trees.getTree(elt);
          default ->
              com.sun.tools.javac.tree.TreeInfo.declarationFor(
                  (com.sun.tools.javac.code.Symbol) elt, (com.sun.tools.javac.tree.JCTree) root);
        };

    if (shouldCache) {
      elementToTreeCache.put(elt, fromElt);
    }
    return fromElt;
  }

  /**
   * Returns true if {@code tree} is within a constructor.
   *
   * @param tree the tree that might be within a constructor
   * @return true if {@code tree} is within a constructor
   */
  protected final boolean isWithinConstructor(Tree tree) {
    MethodTree enclosingMethod = TreePathUtil.enclosingMethod(getPath(tree));
    return enclosingMethod != null && TreeUtils.isConstructor(enclosingMethod);
  }

  /**
   * Sets the path to the tree that an external "visitor" is visiting. The visitor is either a
   * subclass of {@link BaseTypeVisitor} or {@link
   * org.checkerframework.framework.flow.CFAbstractTransfer}.
   *
   * @param visitorTreePath path to the current tree that an external "visitor" is visiting
   */
  public void setVisitorTreePath(@Nullable TreePath visitorTreePath) {
    this.visitorTreePath = visitorTreePath;
  }

  /**
   * Returns the path to the tree that an external "visitor" is visiting. The type factory does not
   * update this value as it computes the types of any tree or element needed to compute the type of
   * the tree being visited. Therefore, this path might not be the path to the tree whose type is
   * being computed. This method should not be used directly. Use {@link #getPath(Tree)} instead.
   *
   * <p>This method is used to save the previous tree path and to give a hint to {@link
   * #getPath(Tree)} on where to look for a tree rather than searching starting at the root.
   *
   * @return the path to the tree that an external "visitor" is visiting
   */
  public @Nullable TreePath getVisitorTreePath() {
    return visitorTreePath;
  }

  /**
   * Gets the path for the given {@link Tree} under the current root by checking from the visitor's
   * current path, and using {@link Trees#getPath(CompilationUnitTree, Tree)} (which is much slower)
   * only if {@code tree} is not found on the current path.
   *
   * <p>Note that the given Tree has to be within the current compilation unit; otherwise, null will
   * be returned.
   *
   * <p>Within a subclass of BaseTypeVisitor, use {@code getCurrentPath()} rather than this method.
   *
   * @param tree the {@link Tree} to get the path for
   * @return the path for {@code tree} under the current root. Returns null if {@code tree} is not
   *     within the current compilation unit.
   */
  public final @Nullable TreePath getPath(@FindDistinct Tree tree) {
    assert root != null
        : "AnnotatedTypeFactory.getPath("
            + tree.getKind()
            + "): root needs to be set when used on trees; factory: "
            + this.getClass().getSimpleName();

    if (tree == null) {
      return null;
    }

    if (artificialTreeMap().containsKey(tree)) {
      return null;
    }

    if (treePathCache.isCached(tree)) {
      return treePathCache.getPath(root, tree);
    }

    TreePath currentPath = visitorTreePath;
    if (currentPath == null) {
      TreePath path = TreePath.getPath(root, tree);
      treePathCache.addPath(tree, path);
      return path;
    }

    // This method uses multiple heuristics to avoid calling
    // TreePath.getPath()

    // If the current path you are visiting is for this tree we are done
    if (currentPath.getLeaf() == tree) {
      treePathCache.addPath(tree, currentPath);
      return currentPath;
    }

    // When running on Daikon, we noticed that a lot of calls happened
    // within a small subtree containing the tree we are currently visiting

    // When testing on Daikon, two steps resulted in the best performance
    if (currentPath.getParentPath() != null) {
      currentPath = currentPath.getParentPath();
      treePathCache.addPath(currentPath.getLeaf(), currentPath);
      if (currentPath.getLeaf() == tree) {
        return currentPath;
      }
      if (currentPath.getParentPath() != null) {
        currentPath = currentPath.getParentPath();
        treePathCache.addPath(currentPath.getLeaf(), currentPath);
        if (currentPath.getLeaf() == tree) {
          return currentPath;
        }
      }
    }

    TreePath pathWithinSubtree = TreePath.getPath(currentPath, tree);
    if (pathWithinSubtree != null) {
      treePathCache.addPath(tree, pathWithinSubtree);
      return pathWithinSubtree;
    }

    // climb the current path till we see that
    // Works when getPath called on the enclosing method, enclosing class.
    TreePath current = currentPath;
    while (current != null) {
      treePathCache.addPath(current.getLeaf(), current);
      if (current.getLeaf() == tree) {
        return current;
      }
      current = current.getParentPath();
    }

    // OK, we give up. Use the cache to look up.
    return treePathCache.getPath(root, tree);
  }

  /**
   * Gets the {@link Element} representing the declaration of the method enclosing a tree AST node.
   * This feature is used to record the enclosing methods of {@link Tree}s that are created
   * internally by the checker.
   *
   * <p>TODO: Find a better way to store information about enclosing Trees.
   *
   * @param tree the {@link Tree} to get the enclosing method for
   * @return the method {@link Element} enclosing the argument, or null if none has been recorded
   */
  public final @Nullable Element getEnclosingElementForArtificialTree(Tree tree) {
    return artificialTreeMap().get(tree);
  }

  /**
   * Adds the given mapping from a synthetic (generated) tree to its enclosing element.
   *
   * <p>See {@code
   * org.checkerframework.framework.flow.CFCFGBuilder.CFCFGTranslationPhaseOne.handleArtificialTree(Tree)}.
   *
   * @param tree artificial tree
   * @param enclosing element that encloses {@code tree}
   */
  public final void setEnclosingElementForArtificialTree(Tree tree, Element enclosing) {
    artificialTreeMap().put(tree, enclosing);
  }

  /**
   * Returns the map from CFG-generated trees to their enclosing elements, which might be another
   * type factory's map.
   *
   * <p>An artificial tree belongs to a control flow graph, and subcheckers share control flow
   * graphs, so all the type factories of a group of subcheckers must agree on which trees are
   * artificial. Otherwise, a subchecker that did not build the CFG treats an artificial tree as an
   * ordinary one and searches the whole compilation unit for it, fruitlessly and repeatedly.
   *
   * @return the map from CFG-generated trees to their enclosing elements
   */
  protected Map<Tree, Element> artificialTreeMap() {
    return artificialTreeToEnclosingElementMap;
  }

  /**
   * Returns true if the type has a valid type mirror, i.e., not an ERROR or OTHER type.
   *
   * @param type an annotated type
   * @return true if the type is a valid annotated type, false otherwise
   */
  static boolean validAnnotatedType(AnnotatedTypeMirror type) {
    if (type == null) {
      return false;
    }
    return validType(type.getUnderlyingType());
  }

  /**
   * Used for asserting that a type is valid for converting to an annotated type.
   *
   * @return true if {@code type} can be converted to an annotated type, false otherwise
   */
  private static boolean validType(TypeMirror type) {
    if (type == null) {
      return false;
    }
    return switch (type.getKind()) {
      case ERROR, OTHER, PACKAGE -> false;
      default -> true;
    };
  }

  /**
   * Parses all annotation files in the following order:
   *
   * <ol>
   *   <li>jdk.astub in the same directory as the checker, if it exists and the ignorejdkastub
   *       option is not supplied
   *   <li>jdkN.astub (where N is the Java version or any higher value) in the same directory as the
   *       checker, if it exists and the ignorejdkastub option is not supplied
   *   <li>Stub files listed in the @StubFiles annotation on the checker; must be in the same
   *       directory as the checker
   *   <li>Stub files provided via the {@code -Astubs} compiler option
   *   <li>Ajava files provided via the {@code -Aajava} compiler option
   * </ol>
   *
   * <p>If a type is annotated with a qualifier from the same hierarchy in more than one stub file,
   * the qualifier in the last stub file is applied.
   *
   * <p>The annotations are stored by side-effecting {@link #stubTypes} and {@link #ajavaTypes}.
   */
  protected void parseAnnotationFiles() {
    stubTypes.parseStubFiles();
    ajavaTypes.parseAjavaFiles();
  }

  /**
   * Returns all of the declaration annotations whose name equals the passed annotation class (or is
   * an alias for it), including annotations:
   *
   * <ul>
   *   <li>on the element
   *   <li>written in stub files
   *   <li>inherited from overridden methods (see {@link InheritedAnnotation})
   *   <li>inherited from superclasses or superinterfaces (see {@link Inherited})
   * </ul>
   *
   * @see #getDeclAnnotationNoAliases
   * @param elt the element to retrieve the declaration annotation from
   * @param annoClass annotation class
   * @return the annotation mirror for annoClass, or null if none exists
   */
  @Override
  public final @Nullable AnnotationMirror getDeclAnnotation(
      Element elt, Class<? extends Annotation> annoClass) {
    if (debugGat) {
      logGat("entering getDeclAnnotation(%s [%s], %s)%n", elt, elt.getKind(), annoClass);
      if (elt.toString().equals("java.lang.CharSequence")) {
        new Error("stack trace").printStackTrace();
      }
    }
    AnnotationMirror result = getDeclAnnotation(elt, annoClass, true);
    if (debugGat) {
      logGat(
          "  exiting getDeclAnnotation(%s [%s], %s) => %s%n",
          elt, elt.getKind(), annoClass, result);
    }
    return result;
  }

  /**
   * Returns the annotation mirror used to annotate this element, whose name equals the passed
   * annotation class. Looks in the same places specified by {@link #getDeclAnnotation(Element,
   * Class)}. Returns null if none exists. Does not check for aliases of the annotation class.
   *
   * <p>Call this method from a checker that needs to alias annotations for one purpose and not for
   * another. For example, in the Lock Checker, {@code @LockingFree} and {@code @ReleasesNoLocks}
   * are both aliases of {@code @SideEffectFree} since they are all considered side-effect-free with
   * regard to the set of locks held before and after the method call. However, a {@code
   * synchronized} block is permitted inside a {@code @ReleasesNoLocks} method but not inside a
   * {@code @LockingFree} or {@code @SideEffectFree} method.
   *
   * @see #getDeclAnnotation
   * @param elt the element to retrieve the declaration annotation from
   * @param annoClass annotation class
   * @return the annotation mirror for annoClass
   */
  public final @Nullable AnnotationMirror getDeclAnnotationNoAliases(
      Element elt, Class<? extends Annotation> annoClass) {
    return getDeclAnnotation(elt, annoClass, false);
  }

  /**
   * Returns true if any annotation file -- a stub file or an ajava file -- is currently being
   * parsed. While an annotation file is being parsed, a query about an element can return an
   * incomplete answer, because the annotations that the file supplies for that element have not
   * been recorded yet. A caller must therefore not cache such an answer.
   *
   * @return true if any annotation file is currently being parsed
   */
  public boolean isParsingAnnotationFiles() {
    return stubTypes.isParsing()
        || ajavaTypes.isParsing()
        || (currentFileAjavaTypes != null && currentFileAjavaTypes.isParsing());
  }

  /**
   * Returns true if the element appears in a stub file. (This currently works only for methods,
   * constructors, and fields.)
   *
   * @param element the element to test
   * @return true if the element appears in a stub file
   */
  public boolean isFromStubFile(Element element) {
    return this.getDeclAnnotation(element, FromStubFile.class) != null;
  }

  /**
   * Returns true if the element is from bytecode and if the element did not appear in a stub file.
   * Currently only works for methods, constructors, and fields.
   *
   * @param element the element to test
   * @return true if the element is from bytecode and did not appear in a stub file
   */
  public boolean isFromByteCode(Element element) {
    if (isFromStubFile(element)) {
      return false;
    }
    return ElementUtils.isElementFromByteCode(element);
  }

  /**
   * Returns true if redundancy between a stub file and bytecode should be reported.
   *
   * <p>For most type systems the default behavior of returning true is correct. For subcheckers,
   * redundancy in one of the type hierarchies can be ok. Such implementations should return false.
   *
   * @return true if the checker should warn about redundancy between a stub file and bytecode
   */
  public boolean shouldWarnIfStubRedundantWithBytecode() {
    return true;
  }

  /**
   * Returns the actual annotation mirror used to annotate this element, whose name equals the
   * passed annotation class (or is an alias for it). Looks in the same places specified by {@link
   * #getDeclAnnotation(Element, Class)}. Returns null if none exists. Might return the canonical
   * annotation that annotationName is an alias for.
   *
   * <p>This is the private implementation of the same-named, public method.
   *
   * <p>An option is provided to not check for aliases of annotations. For example, an annotated
   * type factory might use aliasing for a pair of annotations for convenience while needing in some
   * cases to determine a strict ordering between them, such as when determining whether the
   * annotations on an overrider method are more specific than the annotations of an overridden
   * method.
   *
   * @param elt the element to retrieve the annotation from
   * @param annoClass the class of the annotation to retrieve
   * @param checkAliases if true, the method might return an annotation mirror for an alias of the
   *     requested annotation class name
   * @return the annotation mirror for the requested annotation, or null if not found
   */
  private @Nullable AnnotationMirror getDeclAnnotation(
      Element elt, Class<? extends Annotation> annoClass, boolean checkAliases) {
    AnnotationMirrorSet declAnnos = getDeclAnnotations(elt);

    for (AnnotationMirror am : declAnnos) {
      if (areSameByClass(am, annoClass)) {
        return am;
      }
    }
    if (!checkAliases) {
      return null;
    }
    // Look through aliases.
    DeclAliasInfo declAlias = declAliases.get(annoClass);
    if (declAlias == null) {
      return null;
    }
    for (Class<? extends Annotation> alias : declAlias.aliases()) {
      for (AnnotationMirror am : declAnnos) {
        if (areSameByClass(am, alias)) {
          // TODO: need to copy over elements/fields
          return declAlias.annotationToUse();
        }
      }
    }

    // Not found.
    return null;
  }

  /**
   * Returns all of the declaration annotations on this element including annotations:
   *
   * <ul>
   *   <li>on the element
   *   <li>written in stub files
   *   <li>inherited from overridden methods (see {@link InheritedAnnotation})
   *   <li>inherited from superclasses or superinterfaces (see {@link Inherited})
   * </ul>
   *
   * <p>This method returns the actual annotations, not their aliases. {@link
   * #getDeclAnnotation(Element, Class)} returns aliases.
   *
   * @param elt the element for which to determine annotations
   * @return all of the declaration annotations on this element, written in stub files, or inherited
   */
  public AnnotationMirrorSet getDeclAnnotations(Element elt) {
    AnnotationMirrorSet cachedValue = cacheDeclAnnos.get(elt);
    if (cachedValue != null) {
      // Found in cache, return result.
      return cachedValue;
    }

    AnnotationMirrorSet results = new AnnotationMirrorSet();
    // Retrieving the annotations from the element.
    // This includes annotations inherited from superclasses, but not superinterfaces or
    // overridden methods.
    List<? extends AnnotationMirror> fromEle;
    try {
      fromEle = elements.getAllAnnotationMirrors(elt);
    } catch (com.sun.tools.javac.code.Symbol.CompletionFailure cf) {
      // The failed completion left the unreadable class's symbol erroneous, so the second walk
      // stops where the first one threw and returns what every readable superclass contributed.
      try {
        fromEle = elements.getAllAnnotationMirrors(elt);
      } catch (com.sun.tools.javac.code.Symbol.CompletionFailure cf2) {
        fromEle = elt.getAnnotationMirrors();
      }
      reportCompletionFailure(elt, cf);
    }
    for (AnnotationMirror annotation : fromEle) {
      try {
        results.add(annotation);
      } catch (com.sun.tools.javac.code.Symbol.CompletionFailure cf) {
        // If a CompletionFailure occurs, issue a warning.
        checker.reportWarning(
            annotation.getAnnotationType().asElement(),
            "annotation.not.completed",
            ElementUtils.getQualifiedName(elt),
            annotation);
      }
    }

    // If parsing annotation files, return only the annotations in the element.
    if (isParsingAnnotationFiles()) {
      return results;
    }

    // Add annotations from annotation files.
    results.addAll(stubTypes.getDeclAnnotations(elt));
    results.addAll(ajavaTypes.getDeclAnnotations(elt));
    if (currentFileAjavaTypes != null) {
      results.addAll(currentFileAjavaTypes.getDeclAnnotations(elt));
    }

    if (elt.getKind() == ElementKind.METHOD) {
      // Retrieve the annotations from the overridden method's element.
      inheritOverriddenDeclAnnos((ExecutableElement) elt, results);
    } else if (ElementUtils.isTypeDeclaration(elt)) {
      inheritOverriddenDeclAnnosFromTypeDecl(elt.asType(), results);
    }

    // Add the element and its annotations to the cache.
    cacheDeclAnnos.put(elt, results);
    return results;
  }

  /**
   * Returns true if the given declaration annotation is written on the given element itself --
   * either in source code or in an annotation file -- rather than being inherited.
   *
   * <p>Writing an alias for {@code anno} counts as writing {@code anno}, because {@link
   * #getDeclAnnotation} returns the canonical annotation rather than the alias that is written; see
   * {@link #addAliasedDeclAnnotation}.
   *
   * @param elt an element
   * @param anno a declaration annotation that applies to {@code elt}, in canonical form
   * @return true if {@code anno}, or an alias for it, is written on {@code elt} itself
   */
  public boolean isDeclAnnotationWrittenOn(Element elt, AnnotationMirror anno) {
    if (isDeclAnnotationWrittenOn(elt, am -> AnnotationUtils.areSameByName(am, anno))) {
      return true;
    }
    for (DeclAliasInfo aliasInfo : declAliases.values()) {
      if (AnnotationUtils.areSameByName(aliasInfo.annotationToUse(), anno)
          && isDeclAnnotationWrittenOn(elt, am -> isAnyOfClasses(am, aliasInfo.aliases()))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if some declaration annotation that is written on the given element itself --
   * either in source code or in an annotation file -- satisfies the given predicate.
   *
   * @param elt an element
   * @param pred a predicate over annotations
   * @return true if some annotation written on {@code elt} itself satisfies {@code pred}
   */
  private boolean isDeclAnnotationWrittenOn(Element elt, Predicate<AnnotationMirror> pred) {
    return anyMatch(elt.getAnnotationMirrors(), pred)
        || anyMatch(stubTypes.getDeclAnnotations(elt), pred)
        || anyMatch(ajavaTypes.getDeclAnnotations(elt), pred)
        || (currentFileAjavaTypes != null
            && anyMatch(currentFileAjavaTypes.getDeclAnnotations(elt), pred));
  }

  /**
   * Returns true if the given collection contains an annotation that satisfies the given predicate.
   * Returns false if the collection is null.
   *
   * @param annos a collection of annotations, or null
   * @param pred a predicate over annotations
   * @return true if {@code annos} contains an annotation that satisfies {@code pred}
   */
  private static boolean anyMatch(
      @Nullable Collection<? extends AnnotationMirror> annos, Predicate<AnnotationMirror> pred) {
    if (annos == null) {
      return false;
    }
    for (AnnotationMirror anno : annos) {
      if (pred.test(anno)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given annotation has one of the given classes.
   *
   * @param anno an annotation
   * @param annoClasses annotation classes
   * @return true if {@code anno} has one of the classes in {@code annoClasses}
   */
  private boolean isAnyOfClasses(
      AnnotationMirror anno, Set<Class<? extends Annotation>> annoClasses) {
    for (Class<? extends Annotation> annoClass : annoClasses) {
      if (areSameByClass(anno, annoClass)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Issues a warning that a class file that was needed to compute {@code elt}'s declaration
   * annotations could not be read.
   *
   * @param elt the element whose declaration annotations are incomplete
   * @param completionFailure the failure to read a class file
   */
  private void reportCompletionFailure(
      Element elt, com.sun.tools.javac.code.Symbol.CompletionFailure completionFailure) {
    String eltName = ElementUtils.getQualifiedName(elt);
    try {
      checker.reportWarning(elt, "class.not.completed", eltName, completionFailure.getMessage());
    } catch (com.sun.tools.javac.code.Symbol.CompletionFailure nested) {
      // Deciding whether the warning is suppressed reads the annotations of `elt` and of its
      // enclosing elements, which can fail to read a class file too.
      checker.message(
          Diagnostic.Kind.WARNING,
          // Keep this in sync with the class.not.completed message in messages.properties.
          "Cannot read a class file that is needed by %s: %s. "
              + "Make sure your classpath is set correctly.",
          eltName,
          completionFailure.getMessage());
    }
  }

  /**
   * Adds into {@code results} the inherited declaration annotations found in all elements of the
   * supertypes of {@code typeMirror}. (Both superclasses and superinterfaces.)
   *
   * @param typeMirror type
   * @param results the set of AnnotationMirrors to which this method adds declaration annotations
   */
  private void inheritOverriddenDeclAnnosFromTypeDecl(
      TypeMirror typeMirror, AnnotationMirrorSet results) {
    List<? extends TypeMirror> superTypes = types.directSupertypes(typeMirror);
    for (TypeMirror superType : superTypes) {
      TypeElement elt = TypesUtils.getTypeElement(superType);
      if (elt == null) {
        continue;
      }
      AnnotationMirrorSet superAnnos = getDeclAnnotations(elt);
      for (AnnotationMirror annotation : superAnnos) {
        List<? extends AnnotationMirror> annotationsOnAnnotation;
        try {
          annotationsOnAnnotation =
              annotation.getAnnotationType().asElement().getAnnotationMirrors();
        } catch (com.sun.tools.javac.code.Symbol.CompletionFailure cf) {
          // Fix for Issue 348: If a CompletionFailure occurs, issue a warning.
          checker.reportWarning(
              annotation.getAnnotationType().asElement(),
              "annotation.not.completed",
              ElementUtils.getQualifiedName(elt),
              annotation);
          continue;
        }
        if (containsSameByClass(annotationsOnAnnotation, Inherited.class)
            || AnnotationUtils.containsSameByName(inheritedAnnotations, annotation)) {
          addOrMerge(results, annotation);
        }
      }
    }
  }

  /**
   * Adds into {@code results} the declaration annotations found in all elements that the method
   * element {@code elt} overrides.
   *
   * @param elt method element
   * @param results {@code elt}'s local declaration annotations: the ones found in stub files and in
   *     the element itself
   */
  private void inheritOverriddenDeclAnnos(ExecutableElement elt, AnnotationMirrorSet results) {
    Map<AnnotatedDeclaredType, ExecutableElement> overriddenMethods =
        AnnotatedTypes.overriddenMethods(elements, this, elt);

    if (overriddenMethods == null) {
      return;
    }

    // `@SideEffectsOnly` is not inherited as an annotation, because its `value` element is
    // significant, unlike that of the other inherited declaration annotations.  A method that
    // overrides methods in two supertypes inherits the union of what they permit it to
    // side-effect, rather than the "first one wins" rule of `addOrMerge`;
    // `OverrideChecker` reports any override that thereby side-effects more than a
    // supertype permits.  Furthermore, each expression must be remembered along with the method
    // that declares it, because the expression is parsed in that method's scope.  A
    // `@SideEffectsOnly` written on `elt` itself is authoritative, so in that case nothing is
    // inherited.
    boolean inheritSideEffectsOnly = !containsSameByClass(results, SideEffectsOnly.class);
    // The union of the supertypes' `@SideEffectsOnly` expressions, or null if no supertype has a
    // `@SideEffectsOnly` annotation.  A `LinkedHashMap` for determinism.
    Map<ExecutableElement, List<String>> inheritedSideEffectsOnly = null;

    for (ExecutableElement superElt : overriddenMethods.values()) {
      if (inheritSideEffectsOnly) {
        Map<ExecutableElement, List<String>> superSideEffectsOnly =
            getSideEffectsOnlyExpressionMap(superElt);
        if (superSideEffectsOnly != null) {
          if (inheritedSideEffectsOnly == null) {
            inheritedSideEffectsOnly = new LinkedHashMap<>();
          }
          inheritedSideEffectsOnly.putAll(superSideEffectsOnly);
        }
      }

      AnnotationMirrorSet superAnnos = getDeclAnnotations(superElt);

      for (AnnotationMirror annotation : superAnnos) {
        List<? extends AnnotationMirror> annotationsOnAnnotation;
        try {
          annotationsOnAnnotation =
              annotation.getAnnotationType().asElement().getAnnotationMirrors();
        } catch (com.sun.tools.javac.code.Symbol.CompletionFailure cf) {
          // Fix for Issue 348: If a CompletionFailure occurs, issue a warning.
          checker.reportWarning(
              annotation.getAnnotationType().asElement(),
              "annotation.not.completed",
              ElementUtils.getQualifiedName(elt),
              annotation);
          continue;
        }
        if (containsSameByClass(annotationsOnAnnotation, InheritedAnnotation.class)
            || AnnotationUtils.containsSameByName(inheritedAnnotations, annotation)) {
          addOrMerge(results, annotation);
        }
      }
    }

    if (inheritedSideEffectsOnly != null) {
      inheritedSideEffectsOnlyExpressions.put(elt, inheritedSideEffectsOnly);
    }
  }

  /**
   * Returns the {@code @SideEffectsOnly} expressions that apply to {@code method}: a map from a
   * method declaration to the expressions written in the {@code @SideEffectsOnly} annotation on
   * that declaration. Returns null if no {@code @SideEffectsOnly} annotation applies to {@code
   * method}.
   *
   * <p>The result identifies the method that declares each expression, rather than just the
   * expression strings, because an expression is parsed in the scope of the method that declares
   * it. That scope differs from {@code method}'s scope when {@code method} inherits the annotation:
   * an expression that names a field of the superclass might name a different field, or none at
   * all, in the subclass.
   *
   * <p>A {@code @SideEffectsOnly} annotation written on {@code method} itself is authoritative.
   * Otherwise, {@code method} inherits the union of the annotations on the methods that it
   * overrides.
   *
   * <p>Clients should not side-effect the returned value, which might be aliased to internal state.
   *
   * @param method a method or constructor
   * @return a map from a method declaration to the {@code @SideEffectsOnly} expressions written on
   *     it, or null if no {@code @SideEffectsOnly} annotation applies to {@code method}
   */
  public @Nullable Map<ExecutableElement, List<String>> getSideEffectsOnlyExpressionMap(
      ExecutableElement method) {
    // This call also populates `inheritedSideEffectsOnlyExpressions` for `method`.  Because
    // `@SideEffectsOnly` is not inherited as an annotation, the result is non-null only if the
    // annotation is written on `method` itself.
    AnnotationMirror sideEffectsOnly = getDeclAnnotation(method, SideEffectsOnly.class);
    if (sideEffectsOnly != null) {
      return Collections.singletonMap(method, getSideEffectsOnlyExpressions(sideEffectsOnly));
    }
    return inheritedSideEffectsOnlyExpressions.get(method);
  }

  /**
   * Returns the expressions that are written in the given {@code @SideEffectsOnly} annotation.
   *
   * @param sideEffectsOnly a {@code @SideEffectsOnly} annotation
   * @return the expressions that are written in {@code sideEffectsOnly}
   */
  public List<String> getSideEffectsOnlyExpressions(AnnotationMirror sideEffectsOnly) {
    return AnnotationUtils.getElementValueArray(
        sideEffectsOnly, sideEffectsOnlyValueElement, String.class);
  }

  /**
   * Adds the given annotation to the set, or (future feature) merges it with an existing annotation
   * in the set.
   *
   * @param results a set to side-effect
   * @param annotation an annotation to add to the set
   */
  private void addOrMerge(AnnotationMirrorSet results, AnnotationMirror annotation) {
    if (AnnotationUtils.containsSameByName(results, annotation)) {
      /*
       * TODO: feature request: figure out a way to merge multiple annotations
       * of the same kind. For some annotations this might mean merging some
       * arrays, for others it might mean converting a single annotation into a
       * container annotation. We should define a protected method for subclasses
       * to adapt the behavior.
       * For now, do nothing and just take the first, most concrete, annotation.
      AnnotationMirror prev = null;
      for (AnnotationMirror an : results) {
          if (AnnotationUtils.areSameByName(an, annotation)) {
              prev = an;
              break;
          }
      }
      results.remove(prev);
      AnnotationMirror merged = ...;
      results.add(merged);
      */
    } else {
      results.add(annotation);
    }
  }

  /**
   * Returns a list of all declaration annotations used to annotate the element, which have a
   * meta-annotation (i.e., an annotation on that annotation) with class {@code
   * metaAnnotationClass}.
   *
   * @param element the element for which to determine annotations
   * @param metaAnnotationClass the class of the meta-annotation that needs to be present
   * @return the annotation mirrors at {@code element}, each paired with the annotation mirror (of
   *     type {@code metaAnnotationClass}) used to meta-annotate its declaration
   */
  public List<AnnotationWithMetaAnnotation> getDeclAnnotationWithMetaAnnotation(
      Element element, Class<? extends Annotation> metaAnnotationClass) {
    List<AnnotationWithMetaAnnotation> result = new ArrayList<>();
    AnnotationMirrorSet annotationMirrors = getDeclAnnotations(element);

    for (AnnotationMirror candidate : annotationMirrors) {
      List<? extends AnnotationMirror> metaAnnotationsOnAnnotation;
      try {
        metaAnnotationsOnAnnotation =
            candidate.getAnnotationType().asElement().getAnnotationMirrors();
      } catch (com.sun.tools.javac.code.Symbol.CompletionFailure cf) {
        // Fix for Issue 309: If a CompletionFailure occurs, issue a warning.
        // I didn't find a nicer alternative to check whether the Symbol can be completed.
        // The completer field of a Symbol might be non-null also in successful cases.
        // Issue a warning (exception only happens once) and continue.
        checker.reportWarning(
            candidate.getAnnotationType().asElement(),
            "annotation.not.completed",
            ElementUtils.getQualifiedName(element),
            candidate);
        continue;
      }
      // First call copier, if exception, continue normal modula laws.
      for (AnnotationMirror ma : metaAnnotationsOnAnnotation) {
        if (areSameByClass(ma, metaAnnotationClass)) {
          // This candidate has the right kind of meta-annotation.
          // It might be a real contract, or a list of contracts.
          if (isListForRepeatedAnnotation(candidate)) {
            @SuppressWarnings("deprecation") // concrete annotation class is not known
            List<AnnotationMirror> wrappedCandidates =
                AnnotationUtils.getElementValueArray(
                    candidate, "value", AnnotationMirror.class, false);
            for (AnnotationMirror wrappedCandidate : wrappedCandidates) {
              result.add(new AnnotationWithMetaAnnotation(wrappedCandidate, ma));
            }
          } else {
            result.add(new AnnotationWithMetaAnnotation(candidate, ma));
          }
        }
      }
    }
    return result;
  }

  /** Cache for {@link #isListForRepeatedAnnotation}. */
  private final Map<DeclaredType, Boolean> isListForRepeatedAnnotationCache = new HashMap<>();

  /**
   * Returns true if the given annotation is a wrapper for multiple repeated annotations.
   *
   * @param a an annotation that might be a wrapper
   * @return true if the argument is a wrapper for multiple repeated annotations
   */
  private boolean isListForRepeatedAnnotation(AnnotationMirror a) {
    DeclaredType annotationType = a.getAnnotationType();
    Boolean resultObject = isListForRepeatedAnnotationCache.get(annotationType);
    if (resultObject != null) {
      return resultObject;
    }
    boolean result = isListForRepeatedAnnotationImplementation(annotationType);
    isListForRepeatedAnnotationCache.put(annotationType, result);
    return result;
  }

  /**
   * Returns true if the annotation is a wrapper for multiple repeated annotations.
   *
   * @param annotationType the declaration of the annotation to test
   * @return true if the annotation is a wrapper for multiple repeated annotations
   */
  private boolean isListForRepeatedAnnotationImplementation(DeclaredType annotationType) {
    TypeMirror enclosingType = annotationType.getEnclosingType();
    if (enclosingType == null) {
      return false;
    }
    if (!annotationType.asElement().getSimpleName().contentEquals("List")) {
      return false;
    }
    List<? extends Element> annoElements = annotationType.asElement().getEnclosedElements();
    if (annoElements.size() != 1) {
      return false;
    }
    // TODO: should check that the type of the single element is: "array of enclosingType".
    return true;
  }

  /**
   * Returns a list of all annotations used to annotate this element, which have a meta-annotation
   * (i.e., an annotation on that annotation) with class {@code metaAnnotationClass}.
   *
   * @param element the element at which to look for annotations
   * @param metaAnnotationClass the class of the meta-annotation that needs to be present
   * @return the annotation mirrors at {@code element}, each paired with the annotation mirror used
   *     to annotate it
   */
  public List<AnnotationWithMetaAnnotation> getAnnotationWithMetaAnnotation(
      Element element, Class<? extends Annotation> metaAnnotationClass) {

    AnnotationMirrorSet annotationMirrors = new AnnotationMirrorSet();
    // Consider real annotations.
    annotationMirrors.addAll(getAnnotatedType(element).getPrimaryAnnotations());
    // Consider declaration annotations
    annotationMirrors.addAll(getDeclAnnotations(element));

    List<AnnotationWithMetaAnnotation> result = new ArrayList<>();

    // Go through all annotations found.
    for (AnnotationMirror annotation : annotationMirrors) {
      List<? extends AnnotationMirror> annotationsOnAnnotation =
          annotation.getAnnotationType().asElement().getAnnotationMirrors();
      for (AnnotationMirror a : annotationsOnAnnotation) {
        if (areSameByClass(a, metaAnnotationClass)) {
          result.add(new AnnotationWithMetaAnnotation(annotation, a));
        }
      }
    }
    return result;
  }

  /**
   * An annotation and a meta-annotation on the declaration of that annotation.
   *
   * @param annotation an annotation
   * @param metaAnnotation an annotation on the declaration of {@code annotation}
   */
  public record AnnotationWithMetaAnnotation(
      AnnotationMirror annotation, AnnotationMirror metaAnnotation) {}

  /**
   * Returns true if the {@code annotatedTypeMirror} has a qualifier parameter.
   *
   * @param annotatedTypeMirror the type to check
   * @param top the top of the hierarchy to check
   * @return true if the type has a qualifier parameter
   */
  public boolean hasQualifierParameterInHierarchy(
      AnnotatedTypeMirror annotatedTypeMirror, AnnotationMirror top) {
    return AnnotationUtils.containsSame(getQualifierParameterHierarchies(annotatedTypeMirror), top);
  }

  /**
   * Returns true if the {@code element} has a qualifier parameter.
   *
   * @param element element to check
   * @param top the top of the hierarchy to check
   * @return true if the type has a qualifier parameter
   */
  public boolean hasQualifierParameterInHierarchy(@Nullable Element element, AnnotationMirror top) {
    if (element == null) {
      return false;
    }
    return AnnotationUtils.containsSame(getQualifierParameterHierarchies(element), top);
  }

  /**
   * Returns true if the {@code HasQualifierParameter} annotation was explicitly written on {@code
   * element} for the hierarchy given by {@code top}.
   *
   * @param element the Element to check
   * @param top the top qualifier for the hierarchy to check
   * @return true if the class given by {@code element} has been explicitly annotated with {@code
   *     HasQualifierParameter} for the given hierarchy
   */
  public boolean hasExplicitQualifierParameterInHierarchy(Element element, AnnotationMirror top) {
    return AnnotationUtils.containsSame(
        getSupportedAnnotationsInElementAnnotation(
            element, HasQualifierParameter.class, hasQualifierParameterValueElement),
        top);
  }

  /**
   * Returns true if the {@code NoQualifierParameter} annotation was explicitly written on {@code
   * element} for the hierarchy given by {@code top}.
   *
   * @param element the Element to check
   * @param top the top qualifier for the hierarchy to check
   * @return true if the class given by {@code element} has been explicitly annotated with {@code
   *     NoQualifierParameter} for the given hierarchy
   */
  public boolean hasExplicitNoQualifierParameterInHierarchy(Element element, AnnotationMirror top) {
    return AnnotationUtils.containsSame(
        getSupportedAnnotationsInElementAnnotation(
            element, NoQualifierParameter.class, noQualifierParameterValueElement),
        top);
  }

  /**
   * Returns the set of top annotations representing all the hierarchies for which this type has a
   * qualifier parameter.
   *
   * @param annotatedType the type to check
   * @return the set of top annotations representing all the hierarchies for which this type has a
   *     qualifier parameter
   */
  public AnnotationMirrorSet getQualifierParameterHierarchies(AnnotatedTypeMirror annotatedType) {
    while (annotatedType.getKind() == TypeKind.TYPEVAR
        || annotatedType.getKind() == TypeKind.WILDCARD) {
      if (annotatedType.getKind() == TypeKind.TYPEVAR) {
        annotatedType = ((AnnotatedTypeVariable) annotatedType).getUpperBound();
      } else if (annotatedType.getKind() == TypeKind.WILDCARD) {
        annotatedType = ((AnnotatedWildcardType) annotatedType).getSuperBound();
      }
    }

    if (annotatedType.getKind() != TypeKind.DECLARED) {
      return AnnotationMirrorSet.emptySet();
    }

    AnnotatedDeclaredType declaredType = (AnnotatedDeclaredType) annotatedType;
    Element element = declaredType.getUnderlyingType().asElement();
    if (element == null) {
      return AnnotationMirrorSet.emptySet();
    }
    return getQualifierParameterHierarchies(element);
  }

  /**
   * Returns the set of top annotations representing all the hierarchies for which this element has
   * a qualifier parameter.
   *
   * @param element the Element to check
   * @return the set of top annotations representing all the hierarchies for which this element has
   *     a qualifier parameter
   */
  public AnnotationMirrorSet getQualifierParameterHierarchies(Element element) {
    if (!ElementUtils.isTypeDeclaration(element)) {
      return AnnotationMirrorSet.emptySet();
    }

    AnnotationMirrorSet found = new AnnotationMirrorSet();
    found.addAll(
        getSupportedAnnotationsInElementAnnotation(
            element, HasQualifierParameter.class, hasQualifierParameterValueElement));
    AnnotationMirrorSet hasQualifierParameterTops = new AnnotationMirrorSet();
    PackageElement packageElement = ElementUtils.enclosingPackage(element);

    // Traverse all packages containing this element.
    while (packageElement != null) {
      AnnotationMirrorSet packageDefaultTops =
          getSupportedAnnotationsInElementAnnotation(
              packageElement, HasQualifierParameter.class, hasQualifierParameterValueElement);
      hasQualifierParameterTops.addAll(packageDefaultTops);

      packageElement = ElementUtils.parentPackage(packageElement, elements);
    }

    AnnotationMirrorSet noQualifierParamClasses =
        getSupportedAnnotationsInElementAnnotation(
            element, NoQualifierParameter.class, noQualifierParameterValueElement);
    for (AnnotationMirror anno : hasQualifierParameterTops) {
      if (!AnnotationUtils.containsSame(noQualifierParamClasses, anno)) {
        found.add(anno);
      }
    }

    return found;
  }

  /**
   * Returns a set of supported annotation mirrors corresponding to the annotation classes listed in
   * the value element of an annotation with class {@code annoClass} on {@code element}.
   *
   * @param element the Element to check
   * @param annoClass the class for an annotation that's written on elements, whose value element is
   *     a list of annotation classes. It is always HasQualifierParameter or NoQualifierParameter
   * @param valueElement the {@code value} field/element of an annotation with class {@code
   *     annoClass}
   * @return the set of supported annotations with classes listed in the value element of an
   *     annotation with class {@code annoClass} on the {@code element}. Returns an empty set if
   *     {@code annoClass} is not written on {@code element} or {@code element} is null.
   */
  private AnnotationMirrorSet getSupportedAnnotationsInElementAnnotation(
      @Nullable Element element,
      Class<? extends Annotation> annoClass,
      ExecutableElement valueElement) {
    if (element == null) {
      return AnnotationMirrorSet.emptySet();
    }
    // TODO: caching
    AnnotationMirror annotation = getDeclAnnotation(element, annoClass);
    if (annotation == null) {
      return AnnotationMirrorSet.emptySet();
    }

    AnnotationMirrorSet found = new AnnotationMirrorSet();
    List<@CanonicalName Name> qualClasses =
        AnnotationUtils.getElementValueClassNames(annotation, valueElement);
    for (Name qual : qualClasses) {
      AnnotationMirror annotationMirror = AnnotationBuilder.fromName(elements, qual);
      if (isSupportedQualifier(annotationMirror)) {
        found.add(annotationMirror);
      }
    }
    return found;
  }

  /**
   * A scanner that replaces annotations in one type with annotations from another. Used by {@link
   * #replaceAnnotations(AnnotatedTypeMirror, AnnotatedTypeMirror)} and {@link
   * #replaceAnnotations(AnnotatedTypeMirror, AnnotatedTypeMirror, AnnotationMirror)}.
   */
  private final AnnotatedTypeReplacer annotatedTypeReplacer = new AnnotatedTypeReplacer();

  /**
   * Replaces or adds all annotations from {@code from} to {@code to}. Annotations from {@code from}
   * will be used everywhere they exist, but annotations in {@code to} will be kept anywhere that
   * {@code from} is unannotated.
   *
   * @param from the annotated type mirror from which to take new annotations
   * @param to the annotated type mirror to which the annotations will be added
   */
  public void replaceAnnotations(AnnotatedTypeMirror from, AnnotatedTypeMirror to) {
    annotatedTypeReplacer.visit(from, to);
  }

  /**
   * Replaces or adds annotations in {@code top}'s hierarchy from {@code from} to {@code to}.
   * Annotations from {@code from} will be used everywhere they exist, but annotations in {@code to}
   * will be kept anywhere that {@code from} is unannotated.
   *
   * @param from the annotated type mirror from which to take new annotations
   * @param to the annotated type mirror to which the annotations will be added
   * @param top the top type of the hierarchy whose annotations will be added
   */
  public void replaceAnnotations(
      AnnotatedTypeMirror from, AnnotatedTypeMirror to, AnnotationMirror top) {
    annotatedTypeReplacer.setTop(top);
    annotatedTypeReplacer.visit(from, to);
    annotatedTypeReplacer.setTop(null);
  }

  /** The implementation of the visitor for #containsCapturedTypes. */
  private final SimpleAnnotatedTypeScanner<Boolean, Void> containsCapturedTypes =
      new SimpleAnnotatedTypeScanner<>(
          (type, p) -> TypesUtils.isCapturedTypeVariable(type.getUnderlyingType()),
          Boolean::logicalOr,
          false);

  /**
   * Returns true if {@code type} contains any captured type variables.
   *
   * @param type type to check
   * @return true if {@code type} contains any captured type variables
   */
  public boolean containsCapturedTypes(AnnotatedTypeMirror type) {
    return containsCapturedTypes.visit(type);
  }

  /**
   * Returns the function type that this member reference targets.
   *
   * <p>The function type is the type of the single method declared in the functional interface
   * adapted as if it were invoked using the functional interface as the receiver expression.
   *
   * <p>The target type of a member reference is the type to which it is assigned or cast.
   *
   * @param tree member reference tree
   * @return the function type that this method reference targets
   */
  public AnnotatedExecutableType getFunctionTypeFromTree(MemberReferenceTree tree) {
    return getFnInterfaceFromTree(tree).functionType();
  }

  /**
   * Returns the function type that this lambda targets.
   *
   * <p>The function type is the type of the single method declared in the functional interface
   * adapted as if it were invoked using the functional interface as the receiver expression.
   *
   * <p>The target type of a lambda is the type to which it is assigned or cast.
   *
   * @param tree lambda expression tree
   * @return the function type that this lambda targets
   */
  public AnnotatedExecutableType getFunctionTypeFromTree(LambdaExpressionTree tree) {
    return getFnInterfaceFromTree(tree).functionType();
  }

  /**
   * Returns the functional interface and the function type that this lambda or member reference
   * targets.
   *
   * <p>The function type is the type of the single method declared in the functional interface
   * adapted as if it were invoked using the functional interface as the receiver expression.
   *
   * <p>The target type of a lambda or a method reference is the type to which it is assigned or
   * cast.
   *
   * @param tree lambda expression tree or member reference tree
   * @return the functional interface and the function type that this method reference or lambda
   *     targets
   */
  public FnInterfaceAndType getFnInterfaceFromTree(Tree tree) {

    // Functional interface
    // This is the target type of `tree`.
    AnnotatedTypeMirror functionalInterfaceType = getFunctionalInterfaceType(tree);
    // Functional method
    ExecutableElement fnElement = TreeUtils.findFunction(tree, processingEnv);
    if (functionalInterfaceType.getKind() == TypeKind.INTERSECTION) {
      // The target is an inferred intersection type, as for an argument whose parameter type is
      // `T` where `<T extends A & B>`.  As for an intersection cast, use the bound that declares or
      // inherits the functional method.  Select it before computing the ground target type, so that
      // the function type does not mention captured type variables.
      TypeMirror erasedFnOwner = types.erasure(fnElement.getEnclosingElement().asType());
      for (AnnotatedTypeMirror bound :
          ((AnnotatedIntersectionType) functionalInterfaceType).getBounds()) {
        if (types.isSubtype(types.erasure(bound.getUnderlyingType()), erasedFnOwner)) {
          functionalInterfaceType = bound;
          break;
        }
      }
    }
    if (functionalInterfaceType.getKind() == TypeKind.DECLARED) {
      AnnotatedDeclaredType functionalDeclaredType =
          (AnnotatedDeclaredType) functionalInterfaceType;
      functionalInterfaceType =
          makeGroundTargetType(
              functionalDeclaredType,
              groundTargetJavaType(tree, functionalDeclaredType.getUnderlyingType()),
              TreeUtils.isExplicitlyTypeLambda(tree) ? (LambdaExpressionTree) tree : null,
              fnElement);
    }

    // Function type
    AnnotatedExecutableType functionType =
        AnnotatedTypes.asMemberOf(types, this, functionalInterfaceType, fnElement);
    return new FnInterfaceAndType(functionalInterfaceType, functionType);
  }

  /**
   * If the target of {@code tree} is an intersection type, returns the ground type of each bound of
   * that intersection type that declares or inherits one of {@code methods}, in the order of the
   * bounds. Otherwise, returns null.
   *
   * <p>The target is an intersection type if {@code tree} is cast to one, or if {@code tree} is an
   * argument whose inferred target is one, as for a parameter of type {@code T} where {@code <T
   * extends A & B>}.
   *
   * <p>Each bound is grounded once, and every method of {@code methods} that the bound declares or
   * inherits is a member of that one ground type: the object that {@code tree} evaluates to has a
   * single instantiation of each bound. The ground type argument for a wildcard type argument of a
   * bound is determined as for the bound that {@link #getFnInterfaceFromTree} uses: for an
   * explicitly typed lambda, from the declared types of the lambda's parameters and the parameter
   * types of a method (JLS 18.5.3). That method is the first of {@code methods} that the bound
   * declares or inherits, which is the functional interface method if the bound declares or
   * inherits it. For example, if {@code interface Both<T> extends Wide<T>, Narrow<T>}, and the
   * functional interface method is {@code Narrow.apply}, then for the bound {@code Both<? super
   * String>}, both {@code Narrow.apply} and {@code Wide.apply} are members of the ground type that
   * is determined from {@code Narrow.apply}, as for {@code Both b = ...}.
   *
   * @param tree a lambda or a method reference
   * @param methods the methods through which a call can run {@code tree}, starting with the
   *     functional interface method (see {@link #methodsThatRun})
   * @return the ground type of each bound of the intersection target of {@code tree} that declares
   *     or inherits one of {@code methods}, or null if the target of {@code tree} is not an
   *     intersection type
   */
  private @Nullable List<AnnotatedDeclaredType> groundIntersectionBounds(
      Tree tree, List<ExecutableElement> methods) {
    AnnotatedIntersectionType target = intersectionTargetType(tree);
    if (target == null) {
      return null;
    }
    LambdaExpressionTree explicitlyTypedLambda =
        TreeUtils.isExplicitlyTypeLambda(tree) ? (LambdaExpressionTree) tree : null;
    List<AnnotatedDeclaredType> result = new ArrayList<>();
    for (AnnotatedTypeMirror bound : target.getBounds()) {
      if (bound.getKind() != TypeKind.DECLARED) {
        continue;
      }
      AnnotatedDeclaredType declaredBound = (AnnotatedDeclaredType) bound;
      TypeMirror erasedBound = types.erasure(declaredBound.getUnderlyingType());
      for (ExecutableElement method : methods) {
        if (types.isSubtype(erasedBound, types.erasure(method.getEnclosingElement().asType()))) {
          result.add(
              makeGroundTargetType(
                  declaredBound,
                  groundTargetJavaType(tree, declaredBound.getUnderlyingType()),
                  explicitlyTypedLambda,
                  method));
          break;
        }
      }
    }
    return result;
  }

  /**
   * Returns, for each of {@code groundBounds} that declares or inherits {@code method}, the bound
   * and the type of {@code method} as a member of it. The result is in the order of {@code
   * groundBounds}, and it omits a bound for which the type of {@code method} is the same as for an
   * earlier bound.
   *
   * <p>For example, for {@code (Wide & Narrow<@Nullable String>) () -> null}, where {@code Wide}
   * declares {@code Object get()} and {@code Narrow<T>} declares {@code T get()}, and for {@code
   * method} {@code Wide.get}, the result contains {@code Wide} and the type of {@code Wide.get}.
   * Two bounds can inherit the same method with different type arguments, as {@code P.get} from
   * {@code A extends P<@Nullable String>} and {@code B extends P<String>}; then the result contains
   * both bounds.
   *
   * @param groundBounds the ground bounds of the intersection target of a lambda or method
   *     reference, as {@link #groundIntersectionBounds} returns them
   * @param method a method that a call can run the lambda or method reference through
   * @return each of {@code groundBounds} that declares or inherits {@code method}, and the type of
   *     {@code method} as a member of it
   */
  private List<FnInterfaceAndType> functionTypesInBounds(
      List<AnnotatedDeclaredType> groundBounds, ExecutableElement method) {
    TypeMirror erasedOwner = types.erasure(method.getEnclosingElement().asType());
    List<FnInterfaceAndType> result = new ArrayList<>();
    for (AnnotatedDeclaredType groundBound : groundBounds) {
      if (types.isSubtype(types.erasure(groundBound.getUnderlyingType()), erasedOwner)) {
        AnnotatedExecutableType functionType =
            AnnotatedTypes.asMemberOf(types, this, groundBound, method);
        if (result.stream().noneMatch(b -> b.functionType().equals(functionType))) {
          result.add(new FnInterfaceAndType(groundBound, functionType));
        }
      }
    }
    return result;
  }

  /**
   * Returns the target of {@code tree} if it is an intersection type, or null otherwise.
   *
   * @param tree a lambda or a method reference
   * @return the target of {@code tree} if it is an intersection type, or null otherwise
   */
  private @Nullable AnnotatedIntersectionType intersectionTargetType(Tree tree) {
    TreePath path = getPath(tree);
    if (path == null) {
      throw new BugInCF("No path for tree: " + tree);
    }
    TreePath parentPath = path.getParentPath();
    while (parentPath != null && parentPath.getLeaf() instanceof ParenthesizedTree) {
      parentPath = parentPath.getParentPath();
    }
    AnnotatedTypeMirror target =
        parentPath != null && parentPath.getLeaf() instanceof TypeCastTree cast
            ? getAnnotatedType(cast.getType())
            : getFunctionalInterfaceType(tree);
    return target instanceof AnnotatedIntersectionType intersection ? intersection : null;
  }

  /**
   * Returns, for each method through which a call can run {@code tree} (see {@link
   * #methodsThatRun}), the ground type of the target of {@code tree} that declares or inherits the
   * method and the type of the method as a member of that ground type, except where the check of an
   * overriding method's declaration already covers the method. For an intersection target, the
   * result contains the ground type of each bound that declares or inherits the method (see {@link
   * #groundIntersectionBounds}). The result omits the function type of {@code tree}: that of its
   * functional interface method as a member of the target, or, for an intersection target, of the
   * first bound that declares or inherits that method.
   *
   * <p>A lambda or method reference must satisfy each of the returned types, as well as its
   * function type. The type checker checks it against each of them, and the type of an implicitly
   * typed lambda parameter is the least upper bound of the corresponding parameter types (see
   * {@code TypeFromMemberVisitor}).
   *
   * <p>For example, for {@code (Wide & Narrow<@Nullable String>) () -> null}, where {@code Wide}
   * declares {@code Object get()} and {@code Narrow<T>} declares {@code T get()}, the functional
   * method is {@code Narrow.get}, and the result contains {@code Wide} and the type of {@code
   * Wide.get}. A call through {@code Wide.get} can run the lambda, so the lambda must satisfy the
   * type of {@code Wide.get} as well as that of {@code Narrow.get}. Likewise, if {@code interface
   * Both extends Wide, Narrow<@Nullable String> {}}, then for {@code Both b = () -> null}, the
   * result contains {@code Both} and the type of {@code Wide.get} as a member of {@code Both}. For
   * {@code (A & B) () -> null}, where {@code A extends P<@Nullable String>} and {@code B extends
   * P<String>}, the functional method is {@code P.get}, and the result contains {@code B} and the
   * type of {@code P.get} as a member of {@code B}.
   *
   * <p>The result omits a method as a member of a type that declares or inherits a method that
   * overrides it and through which a call can run {@code tree}. The check of the overriding
   * method's declaration compares the two methods' types as members of that type, and {@code tree}
   * is checked against the overriding method, or against a method that overrides it in turn. For
   * example, if {@code A extends P<@Nullable String>} overrides {@code P.get()} by {@code @Nullable
   * String get()}, and {@code B extends P<String>} does not override it, then for {@code (A & B) ()
   * -> null}, the result omits {@code P.get} as a member of {@code A}, but not as a member of
   * {@code B}: no declaration check compares {@code A.get} with the type of {@code P.get} as a
   * member of {@code B}. By contrast, two methods that a functional interface merely inherits,
   * neither of which overrides the other, are compared by no declaration check.
   *
   * @param tree a lambda or a method reference
   * @return the ground type and the method type of each method through which a call can run {@code
   *     tree}, other than the function type of {@code tree}, and against which nothing else checks
   *     {@code tree}
   */
  public List<FnInterfaceAndType> getOtherFunctionTypes(Tree tree) {
    ExecutableElement functionalMethod = TreeUtils.findFunction(tree, processingEnv);
    List<ExecutableElement> methods = methodsThatRun(tree, functionalMethod);
    boolean intersectionTarget = TreeUtils.typeOf(tree).getKind() == TypeKind.INTERSECTION;
    if (methods.size() == 1 && !intersectionTarget) {
      // Only the bounds of an intersection target can give one method several types.
      return Collections.emptyList();
    }
    // For each method in `methods`, the other methods in `methods` that override it.
    Map<ExecutableElement, List<ExecutableElement>> overriders = new HashMap<>();
    for (ExecutableElement method : methods) {
      for (ExecutableElement overridden : ElementUtils.getOverriddenMethods(method, types)) {
        overriders.computeIfAbsent(overridden, k -> new ArrayList<>()).add(method);
      }
    }
    List<FnInterfaceAndType> result = new ArrayList<>();
    // The ground bounds of an intersection target.  Each bound is grounded once, for all of
    // `methods`.
    List<AnnotatedDeclaredType> groundBounds =
        intersectionTarget ? groundIntersectionBounds(tree, methods) : null;
    // The ground target type, which is computed only if a method of a non-intersection target needs
    // it.
    AnnotatedTypeMirror groundTarget = null;
    for (ExecutableElement method : methods) {
      List<ExecutableElement> methodOverriders =
          overriders.getOrDefault(method, Collections.emptyList());
      if (groundBounds != null) {
        List<FnInterfaceAndType> bounds = functionTypesInBounds(groundBounds, method);
        // The first bound that declares or inherits `functionalMethod` gives the function type of
        // `tree`.  Another bound can inherit `functionalMethod` with different type arguments.
        if (method.equals(functionalMethod)) {
          bounds = bounds.subList(1, bounds.size());
        }
        for (FnInterfaceAndType bound : bounds) {
          if (!isOverriddenIn(bound.functionalInterfaceType(), methodOverriders)) {
            result.add(bound);
          }
        }
        continue;
      }
      if (method.equals(functionalMethod) || !methodOverriders.isEmpty()) {
        continue;
      }
      // The target is not an intersection type, so it declares or inherits `method`.
      if (groundTarget == null) {
        groundTarget = getFnInterfaceFromTree(tree).functionalInterfaceType();
      }
      if (!(groundTarget instanceof AnnotatedDeclaredType)) {
        // A wildcard of a raw type; see `BaseTypeVisitor.checkMethodReferenceAsOverride`.
        continue;
      }
      result.add(
          new FnInterfaceAndType(
              groundTarget, AnnotatedTypes.asMemberOf(types, this, groundTarget, method)));
    }
    return result;
  }

  /**
   * Returns true if {@code type} declares or inherits one of {@code overriders}.
   *
   * @param type a ground bound of an intersection-type target of a lambda or method reference
   * @param overriders methods that override a given method
   * @return true if {@code type} is a subtype of the class or interface that declares one of {@code
   *     overriders}
   */
  private boolean isOverriddenIn(AnnotatedTypeMirror type, List<ExecutableElement> overriders) {
    TypeMirror erasedType = types.erasure(type.getUnderlyingType());
    for (ExecutableElement overrider : overriders) {
      if (types.isSubtype(erasedType, types.erasure(overrider.getEnclosingElement().asType()))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the methods through which a call can run the given lambda or method reference: the
   * functional interface method that it implements, and every other method of the functional
   * interface or of its supertypes that is override-equivalent to that method in the functional
   * interface (JLS 8.4.2). The latter include each method that the functional interface method
   * overrides, and each abstract method that the functional interface inherits from another
   * superinterface, as {@code A.run} and {@code B.run} in {@code interface C extends A, B}.
   *
   * <p>If the target of the lambda or method reference is an intersection type, as in {@code (A &
   * B) C::m} or as for an argument whose parameter type is {@code T} where {@code <T extends A &
   * B>}, the result also includes each method of every bound and of its supertypes that is
   * override-equivalent to the functional interface method as a member of that bound, as javac
   * grounds it. The object that the lambda or method reference evaluates to has every bound's type,
   * so a call through any of those methods can run it. Likewise, for a target that is a
   * parameterized type, the result includes each method that is override-equivalent to the
   * functional interface method as a member of the ground target type, as {@code DefaultRun.run}
   * for a target {@code StringRun<String>}, where {@code interface DefaultRun<T> { default void
   * run(T x) {} }} and {@code interface StringRun<T> extends DefaultRun<T> { void run(String x);
   * }}.
   *
   * <p>The result contains no method of {@code Object}. A public method of {@code Object} is never
   * a functional interface method (JLS 9.8), and code outside {@code java.lang} cannot call a
   * protected method of {@code Object}, such as {@code clone}, on the object that a lambda or a
   * method reference evaluates to.
   *
   * @param tree a lambda or a method reference
   * @param functionalMethod the functional interface method that {@code tree} implements
   * @return the methods through which a call can run {@code tree}, starting with {@code
   *     functionalMethod}
   * @see #callableDeclarationsThatRun
   */
  public List<ExecutableElement> methodsThatRun(Tree tree, ExecutableElement functionalMethod) {
    return callableDeclarationsThatRun(tree, functionalMethod).stream()
        .map(CallableDeclaration::declaration)
        .toList();
  }

  /**
   * A method through which a call can run an implementation, together with the type through which
   * such a call is made.
   *
   * @param declaration a method that a call might invoke
   * @param receiverType a type of which {@code declaration} is a member, and that every receiver of
   *     such a call has
   */
  public record CallableDeclaration(ExecutableElement declaration, DeclaredType receiverType) {}

  /**
   * Returns the methods that {@link #methodsThatRun} returns, each together with the type through
   * which a call to it can run the given lambda or method reference: the type that declares or
   * inherits the functional interface method, or, for a method of another bound of an intersection
   * cast, that bound.
   *
   * @param tree a lambda or a method reference
   * @param functionalMethod the functional interface method that {@code tree} implements
   * @return the methods through which a call can run {@code tree}, starting with {@code
   *     functionalMethod}, each with the type through which such a call is made
   */
  public List<CallableDeclaration> callableDeclarationsThatRun(
      Tree tree, ExecutableElement functionalMethod) {
    List<DeclaredType> targetBounds = intersectionTargetBounds(tree);
    TypeElement owner = (TypeElement) functionalMethod.getEnclosingElement();
    TypeMirror erasedOwner = types.erasure(owner.asType());
    // The type that the functional method is a member of.  For an intersection target, it is one of
    // the ground bounds.
    DeclaredType targetType = null;
    for (DeclaredType bound : targetBounds) {
      if (types.isSubtype(types.erasure(bound), erasedOwner)) {
        targetType = bound;
        break;
      }
    }
    // The ground target types, as javac attributes them, through whose members the methods that
    // can run `tree` are found:  the bounds of an intersection target, or else the target type.
    List<DeclaredType> groundTargets = targetBounds;
    if (targetType == null) {
      TypeMirror treeType = TreeUtils.typeOf(tree);
      if (treeType instanceof DeclaredType declaredTreeType
          && types.isSubtype(types.erasure(declaredTreeType), erasedOwner)) {
        targetType = declaredTreeType;
        if (declaredTreeType.getTypeArguments().stream()
            .noneMatch(arg -> arg.getKind() == TypeKind.WILDCARD)) {
          groundTargets = Collections.singletonList(declaredTreeType);
        }
      } else {
        targetType = (DeclaredType) owner.asType();
      }
    }

    List<CallableDeclaration> result = new ArrayList<>();
    // The declarations in `result`, for fast membership tests.
    Set<ExecutableElement> found = new HashSet<>();
    result.add(new CallableDeclaration(functionalMethod, targetType));
    found.add(functionalMethod);
    TypeElement functionalInterface = (TypeElement) targetType.asElement();
    // Use the functional interface's declared type, whose type arguments are its own type
    // variables, so that a wildcard in the type of `tree` does not matter.
    DeclaredType interfaceType = (DeclaredType) functionalInterface.asType();
    ExecutableType functionalMethodType =
        (ExecutableType) types.asMemberOf(interfaceType, functionalMethod);
    for (TypeElement supertype :
        ElementUtils.getAllSupertypes(functionalInterface, processingEnv)) {
      if (TypesUtils.isObject(supertype.asType())) {
        continue;
      }
      for (ExecutableElement method : ElementFilter.methodsIn(supertype.getEnclosedElements())) {
        if (!method.equals(functionalMethod)
            && isOverrideEquivalent(method, interfaceType, functionalMethod, functionalMethodType)
            && found.add(method)) {
          result.add(new CallableDeclaration(method, targetType));
        }
      }
    }

    if (!groundTargets.isEmpty()) {
      // The ground targets' type arguments are the ones that javac grounded, so compare against
      // the functional method as a member of the target type, whose type arguments are also
      // grounded by javac.  The target type is one of `groundTargets`, because one of them
      // declares or inherits the functional method.
      ExecutableType targetMethodType =
          (ExecutableType) types.asMemberOf(targetType, functionalMethod);
      // A supertype that the loop above visited is visited again, because one of its methods
      // might match only as a member of a ground target.  For example, given `interface X<T> {
      // default void run(T x) {} }` and `interface Y<T> extends X<T> { void run(String x); }`, a
      // lambda whose target is `Y<String>` or `Y<String> & Serializable` implements `Y.run`, and
      // `X.run` matches it as a member of `Y<String>` but not as a member of `Y<T>`.
      Set<TypeElement> visited = new HashSet<>();
      for (DeclaredType bound : groundTargets) {
        for (TypeElement supertype :
            ElementUtils.getAllSupertypes((TypeElement) bound.asElement(), processingEnv)) {
          if (!visited.add(supertype) || TypesUtils.isObject(supertype.asType())) {
            continue;
          }
          for (ExecutableElement method :
              ElementFilter.methodsIn(supertype.getEnclosedElements())) {
            if (!found.contains(method)
                && isOverrideEquivalent(method, bound, functionalMethod, targetMethodType)) {
              found.add(method);
              result.add(new CallableDeclaration(method, bound));
            }
          }
        }
      }
    }
    return result;
  }

  /**
   * Returns true if {@code method}, as a member of {@code type}, is an instance method that is
   * override-equivalent to {@code functionalMethod}, whose type is {@code functionalMethodType}
   * (JLS 8.4.2).
   *
   * @param method a method of {@code type} or of one of its supertypes
   * @param type a type
   * @param functionalMethod a functional interface method
   * @param functionalMethodType the type of {@code functionalMethod}, as a member of a subtype or a
   *     supertype of {@code type}
   * @return true if {@code method} is override-equivalent to {@code functionalMethod}
   */
  private boolean isOverrideEquivalent(
      ExecutableElement method,
      DeclaredType type,
      ExecutableElement functionalMethod,
      ExecutableType functionalMethodType) {
    if (!method.getSimpleName().contentEquals(functionalMethod.getSimpleName())
        || method.getModifiers().contains(Modifier.STATIC)
        || method.getModifiers().contains(Modifier.PRIVATE)) {
      return false;
    }
    ExecutableType methodType = (ExecutableType) types.asMemberOf(type, method);
    return types.isSubsignature(functionalMethodType, methodType)
        || types.isSubsignature(methodType, functionalMethodType);
  }

  /**
   * If the target of the given lambda or method reference is an intersection type, returns the
   * bounds of that type that are class or interface types. Otherwise, returns an empty list.
   *
   * <p>The target is an intersection type if the lambda or method reference is cast to one, or if
   * it is an argument whose inferred target is one, as for a parameter of type {@code T} where
   * {@code <T extends A & B>}.
   *
   * <p>The bounds are those of javac's type for the lambda or method reference, not those of the
   * written type. They are ground (JLS 9.9, 15.27.3): javac instantiates each bound with the
   * parameter types of an explicitly typed lambda (JLS 18.5.3) and replaces it by a
   * parameterization without wildcards. For example, the bound {@code Open<? super Callback>}
   * becomes {@code Open<Callback>}, or {@code Open<Object>} if the lambda's parameter is declared
   * as {@code Object}. These are the bounds that javac uses when it determines which methods the
   * lambda or method reference implements.
   *
   * @param tree a lambda or a method reference
   * @return the ground bounds, as javac attributes them, of the intersection type that is the
   *     target of {@code tree}, or an empty list
   */
  private List<DeclaredType> intersectionTargetBounds(Tree tree) {
    if (!(TreeUtils.typeOf(tree) instanceof IntersectionType intersection)) {
      return Collections.emptyList();
    }
    List<DeclaredType> result = new ArrayList<>();
    for (TypeMirror bound : intersection.getBounds()) {
      if (bound.getKind() == TypeKind.DECLARED) {
        result.add((DeclaredType) bound);
      }
    }
    return result;
  }

  /**
   * How a part of a lambda parameter type constrains the ground type argument {@code G} for a type
   * variable {@code T}, according to the position of the corresponding occurrence of {@code T} in
   * the parameter type of the functional method. A lambda parameter accepts the functional method's
   * parameter when the functional method's parameter type, with {@code G} for {@code T}, is a
   * subtype of the lambda parameter type.
   */
  private enum ParameterPartVariance {
    /**
     * {@code G} must be a subtype of the part, as for a parameter of type {@code T} or {@code
     * List<? extends T>}.
     */
    COVARIANT,
    /**
     * {@code G} must be a supertype of the part, as for a parameter of type {@code List<? super
     * T>}.
     */
    CONTRAVARIANT,
    /** {@code G} must be the part, as for a parameter of type {@code List<T>}. */
    INVARIANT;

    /**
     * Returns the variance of the bound of a {@code ? super} wildcard at a position with this
     * variance.
     *
     * @return the opposite variance, or {@link #INVARIANT} for {@link #INVARIANT}
     */
    ParameterPartVariance flip() {
      return switch (this) {
        case COVARIANT -> CONTRAVARIANT;
        case CONTRAVARIANT -> COVARIANT;
        case INVARIANT -> INVARIANT;
      };
    }
  }

  /**
   * A part of a declared parameter type of an explicitly typed lambda that corresponds to an
   * occurrence of a type variable {@code T} in a parameter type of the functional method. For
   * example, if the functional method's parameter type is {@code List<@Nullable T>} and the
   * lambda's is {@code List<@Nullable String>}, then the part is {@code @Nullable String}.
   *
   * @param type the part of the lambda parameter type
   * @param variance the variance of the position of the occurrence
   * @param occurrenceQualifiers the primary qualifiers of the occurrence, such as {@code @Nullable}
   *     for {@code @Nullable T}; empty for an unannotated occurrence. Substitution replaces the
   *     ground type argument's primary qualifiers by them, so in their hierarchies the part does
   *     not constrain the primary qualifier of the ground type argument.
   */
  private record ParameterPart(
      AnnotatedTypeMirror type,
      ParameterPartVariance variance,
      AnnotationMirrorSet occurrenceQualifiers) {}

  /**
   * Returns the parts of the declared parameter types of an explicitly typed lambda that correspond
   * to occurrences of {@code typeVariable} in the parameter types of the functional method that the
   * lambda implements.
   *
   * @param functionalParamTypes the parameter types of the functional method, as computed by {@link
   *     #functionalMethodParameterTypes}; not side-effected
   * @param lambdaParamTypes the declared parameter types of the lambda; not side-effected
   * @param typeVariable a type parameter of the functional interface that is the target of the
   *     lambda
   * @return the parts of {@code lambdaParamTypes} that correspond to occurrences of {@code
   *     typeVariable} in {@code functionalParamTypes}
   */
  private List<ParameterPart> lambdaParameterParts(
      List<AnnotatedTypeMirror> functionalParamTypes,
      List<AnnotatedTypeMirror> lambdaParamTypes,
      TypeVariable typeVariable) {
    List<ParameterPart> parts = new ArrayList<>();
    for (int i = 0; i < functionalParamTypes.size(); i++) {
      // Combining the parts might side-effect them, so use a copy of the lambda parameter type,
      // which other type variables use too.
      addPartsAtTypeVariable(
          functionalParamTypes.get(i),
          lambdaParamTypes.get(i).deepCopy(),
          typeVariable,
          ParameterPartVariance.COVARIANT,
          parts);
    }
    return parts;
  }

  /**
   * Returns the ground type argument for a type variable that the declared parameter types of an
   * explicitly typed lambda determine, from the parts of those types that correspond to occurrences
   * of the type variable. For example, suppose that the functional interface is {@code Function<T,
   * R>} and the type variable is {@code T}. If the lambda is {@code (Object x) -> x.toString()},
   * then the result is the type of {@code x}. If the parameter type of the functional method were
   * {@code List<T>} and the lambda were {@code (List<Object> x) -> x.size()}, then the result would
   * be the type argument of the type of {@code x}.
   *
   * <p>Each part constrains the ground type argument according to its {@link
   * ParameterPartVariance}. If any part is at an invariant position, the result is the greatest
   * lower bound of those parts. Otherwise, if any part is at a covariant position, as each part is
   * in {@code void accept(T a, T b)}, the result is the greatest lower bound of those parts, so
   * that every parameter of the lambda accepts it. Otherwise, the result is the least upper bound
   * of the parts at contravariant positions and of {@code lowerBound}.
   *
   * <p>A part that corresponds to an occurrence of the type variable that has a primary qualifier
   * in some hierarchy, such as {@code @Nullable T}, constrains every part of the ground type
   * argument except its primary qualifier in that hierarchy, which substitution replaces there. An
   * occurrence such as {@code @Initialized T} under the Nullness Checker still constrains the
   * primary qualifier in the nullness hierarchy. In each hierarchy, the primary qualifier of the
   * result comes from the parts that constrain it, combined in the same way. If no part constrains
   * the primary qualifier in some hierarchy, then the result has the effective qualifier of {@code
   * lowerBound} in that hierarchy as its primary qualifier if it is a declared or array type, whose
   * nested qualifiers the parts constrain, and otherwise the result is null.
   *
   * @param parts the parts of the lambda's declared parameter types that correspond to occurrences
   *     of the type variable, as computed by {@link #lambdaParameterParts}; not side-effected
   * @param lowerBound the lower bound of the wildcard type argument for the type variable; not
   *     side-effected
   * @return the ground type argument for the type variable that the declared parameter types of the
   *     lambda determine, or null if no part of them constrains it
   */
  private @Nullable AnnotatedTypeMirror lambdaParameterTypeFor(
      List<ParameterPart> parts, AnnotatedTypeMirror lowerBound) {
    AnnotatedTypeMirror result = combineLambdaParameterParts(parts, lowerBound);
    if (result == null) {
      return null;
    }
    // Adding a primary qualifier to a type variable changes its bounds, and removing the qualifier
    // does not restore them.  So if the result is a type variable, start from an unannotated use
    // of it, because the result might have no primary qualifier in some hierarchy.
    result =
        result.getKind() == TypeKind.TYPEVAR
            ? unannotatedUse((TypeVariable) result.getUnderlyingType())
            : result.deepCopy();
    boolean declaredOrArray =
        result.getKind() == TypeKind.DECLARED || result.getKind() == TypeKind.ARRAY;
    // The effective qualifiers of lowerBound, computed only if needed.
    AnnotationMirrorSet lowerBoundAnnos = null;
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      List<ParameterPart> primaryParts = new ArrayList<>(parts);
      primaryParts.removeIf(part ->
          qualHierarchy.findAnnotationInHierarchy(part.occurrenceQualifiers(), top) != null);
      AnnotatedTypeMirror primarySource = combineLambdaParameterParts(primaryParts, lowerBound);
      AnnotationMirror anno;
      if (primarySource != null) {
        // primarySource might have no primary qualifier in this hierarchy, as an unannotated type
        // variable does, so do not keep the primary qualifier of the other parts.
        anno = primarySource.getPrimaryAnnotationInHierarchy(top);
      } else if (declaredOrArray) {
        if (lowerBoundAnnos == null) {
          lowerBoundAnnos = AnnotatedTypes.findEffectiveAnnotations(qualHierarchy, lowerBound);
        }
        anno = qualHierarchy.findAnnotationInHierarchy(lowerBoundAnnos, top);
      } else {
        return null;
      }
      result.removePrimaryAnnotationInHierarchy(top);
      if (anno != null) {
        result.addAnnotation(anno);
      }
    }
    return result;
  }

  /**
   * Returns a use of {@code typeVariable} that has no primary qualifiers. The declaration of {@code
   * typeVariable} supplies the qualifiers of its bounds.
   *
   * @param typeVariable a type variable
   * @return a use of {@code typeVariable} that has no primary qualifiers
   */
  private AnnotatedTypeMirror unannotatedUse(TypeVariable typeVariable) {
    return getAnnotatedType(typeVariable.asElement()).asUse();
  }

  /**
   * Returns true if the declared parameter types of an explicitly typed lambda accept {@code
   * typeArg} as the ground type argument for a type variable. That is, {@code typeArg}, with the
   * primary qualifiers of the corresponding occurrence of the type variable, satisfies the
   * constraint that {@link ParameterPartVariance} describes for each part.
   *
   * @param parts the parts of the lambda's declared parameter types that correspond to occurrences
   *     of the type variable, as computed by {@link #lambdaParameterParts}; not side-effected
   * @param typeArg a candidate ground type argument for the type variable; not side-effected
   * @return true if the declared parameter types of the lambda accept {@code typeArg}
   */
  private boolean lambdaParametersAccept(List<ParameterPart> parts, AnnotatedTypeMirror typeArg) {
    for (ParameterPart part : parts) {
      AnnotatedTypeMirror instance = typeArg;
      if (!part.occurrenceQualifiers().isEmpty()) {
        instance = typeArg.deepCopy();
        instance.replaceAnnotations(part.occurrenceQualifiers());
      }
      if (part.variance() != ParameterPartVariance.CONTRAVARIANT
          && !isJavaAndAnnotatedSubtype(instance, part.type())) {
        return false;
      }
      if (part.variance() != ParameterPartVariance.COVARIANT
          && !isJavaAndAnnotatedSubtype(part.type(), instance)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if {@code subtype} is a subtype of {@code supertype}, considering both Java types
   * and qualifiers. By contrast, {@link TypeHierarchy#isSubtype(AnnotatedTypeMirror,
   * AnnotatedTypeMirror)} can crash if the Java types are not in the subtype relationship.
   *
   * @param subtype the possible subtype
   * @param supertype the possible supertype
   * @return true if {@code subtype} is a subtype of {@code supertype}
   */
  private boolean isJavaAndAnnotatedSubtype(
      AnnotatedTypeMirror subtype, AnnotatedTypeMirror supertype) {
    return types.isSubtype(subtype.getUnderlyingType(), supertype.getUnderlyingType())
        && getTypeHierarchy().isSubtype(subtype, supertype);
  }

  /**
   * Combines parts of the declared parameter types of an explicitly typed lambda, for {@link
   * #lambdaParameterTypeFor}. If any part is at an invariant position, the result is the greatest
   * lower bound of those parts. Otherwise, the result is the greatest lower bound of the parts at
   * covariant positions, if any, or else the least upper bound of the parts at contravariant
   * positions and of {@code lowerBound}.
   *
   * <p>A part at a contravariant position requires the ground type argument to be a supertype of
   * the part, and the target requires it to be a supertype of {@code lowerBound}, so the least
   * upper bound satisfies both. If {@code lowerBound} is already a supertype of every such part,
   * the result is {@code lowerBound}. The caller checks the result against the declared bound of
   * the type parameter.
   *
   * @param parts the parts to combine; not side-effected
   * @param lowerBound the lower bound of the wildcard type argument for the type variable; not
   *     side-effected
   * @return the combination of {@code parts}, which might be one of them, or null if there are none
   */
  private @Nullable AnnotatedTypeMirror combineLambdaParameterParts(
      List<ParameterPart> parts, AnnotatedTypeMirror lowerBound) {
    ParameterPartVariance glbVariance =
        parts.stream().anyMatch(part -> part.variance() == ParameterPartVariance.INVARIANT)
            ? ParameterPartVariance.INVARIANT
            : ParameterPartVariance.COVARIANT;
    AnnotatedTypeMirror result = null;
    for (ParameterPart part : parts) {
      if (part.variance() == glbVariance) {
        result =
            (result == null
                ? part.type()
                : lambdaParameterPartsGLB(result, part.type(), new ArrayList<>()));
      }
    }
    if (result == null && !parts.isEmpty()) {
      // Every part is at a contravariant position.
      result = lowerBound;
      for (ParameterPart part : parts) {
        result = lambdaParameterPartsLUB(result, part.type(), new ArrayList<>());
      }
    }
    return result;
  }

  /**
   * Two declared types whose type arguments {@link #lambdaParameterPartsGLB} or {@link
   * #refineLambdaParameterPartsLUB} is combining. Those methods follow the {@code extends} bounds
   * of wildcards. The {@code extends} bound of {@code ?} is the bound of the type parameter, which
   * can contain the very type whose type argument is {@code ?}: for {@code class C<E extends
   * C<?>>}, the {@code extends} bound of {@code ?} in {@code C<?>} is {@code C<?>}. So that the
   * methods terminate, they do not combine the type arguments of two types while already combining
   * those of the same two Java types.
   *
   * @param isGlb true if the greatest lower bound is being computed, false if the least upper bound
   * @param type1 the first Java type
   * @param type2 the second Java type
   */
  private record CombinedPair(boolean isGlb, TypeMirror type1, TypeMirror type2) {}

  /**
   * Returns true if {@code enclosing} contains the given pair. See {@link CombinedPair}.
   *
   * @param enclosing the pairs whose type arguments are being combined
   * @param isGlb true if the greatest lower bound is being computed, false if the least upper bound
   * @param type1 the first type
   * @param type2 the second type
   * @return true if the type arguments of {@code type1} and {@code type2} are being combined
   */
  private boolean isBeingCombined(
      List<CombinedPair> enclosing,
      boolean isGlb,
      AnnotatedTypeMirror type1,
      AnnotatedTypeMirror type2) {
    for (CombinedPair pair : enclosing) {
      if (pair.isGlb() == isGlb
          && types.isSameType(pair.type1(), type1.getUnderlyingType())
          && types.isSameType(pair.type2(), type2.getUnderlyingType())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the greatest lower bound of two parts of the declared parameter types of an explicitly
   * typed lambda, for {@link #lambdaParameterTypeFor}. It is the result of {@link
   * AnnotatedTypes#annotatedGLB}, except that the greatest lower bound of two array types also has
   * the greatest lower bound of their component types as its component type. When one Java type is
   * a subtype of the other, {@link AnnotatedTypes#annotatedGLB} combines only the primary
   * qualifiers and keeps the nested qualifiers of one of the types, but arrays are covariant, so
   * for example the greatest lower bound of {@code @Nullable Object[]} and {@code Object[]} is
   * {@code Object[]} in either order. Likewise, the greatest lower bound of two instantiations of
   * the same generic class has, for each wildcard type argument without a {@code super} bound, the
   * greatest lower bound of the two {@code extends} bounds; for each wildcard type argument with a
   * {@code super} bound, the least upper bound of the two {@code super} bounds, as computed by
   * {@link #lambdaParameterPartsLUB}, and the greatest lower bound of the two wildcards' upper
   * qualifiers; and for each type argument that the type hierarchy treats as {@link
   * org.checkerframework.framework.qual.Covariant}, the greatest lower bound of the two type
   * arguments. For example, the greatest lower bound of {@code View<? extends @Nullable String>}
   * and {@code View<? extends String>} is {@code View<? extends String>} in either order, and so is
   * the greatest lower bound of {@code View<?>} and {@code View<? extends String>} if the bound of
   * the type parameter of {@code View} is {@code @Nullable Object}. In either order, the greatest
   * lower bound of {@code View<? super String>} and {@code View<? super @Nullable String>} is
   * {@code View<? super @Nullable String>}, and that of {@code View<@Nullable ? super String>} and
   * {@code View<@NonNull ? super String>} is {@code View<@NonNull ? super String>}.
   *
   * @param type1 a part of a lambda parameter type
   * @param type2 a part of a lambda parameter type
   * @param enclosing the pairs of types whose type arguments are being combined; if it contains the
   *     Java types of {@code type1} and {@code type2}, this method does not combine their type
   *     arguments. Side-effected during this call, but unchanged when it returns.
   * @return the greatest lower bound of {@code type1} and {@code type2}
   */
  private AnnotatedTypeMirror lambdaParameterPartsGLB(
      AnnotatedTypeMirror type1, AnnotatedTypeMirror type2, List<CombinedPair> enclosing) {
    if (type1.getKind() == TypeKind.TYPEVAR && type2.getKind() == TypeKind.TYPEVAR) {
      // For two uses of a type variable, such as `E` and `@NonNull E`, `annotatedGLB` can keep the
      // first one, whose upper bound is not a subtype of the second one's.  So the result would
      // depend on the order of the lambda's parameters.  If one is a subtype of the other, it is
      // the greatest lower bound.
      if (getTypeHierarchy().isSubtype(type1, type2)) {
        return type1;
      } else if (getTypeHierarchy().isSubtype(type2, type1)) {
        return type2;
      }
    }
    AnnotatedTypeMirror glb = AnnotatedTypes.annotatedGLB(this, type1, type2);
    @SuppressWarnings("interning:not.interned") // reference equality: glb is an argument
    boolean glbIsArgument = glb == type1 || glb == type2;
    if (glb.getKind() == TypeKind.ARRAY
        && type1 instanceof AnnotatedArrayType array1
        && type2 instanceof AnnotatedArrayType array2) {
      if (glbIsArgument) {
        // Do not side-effect an argument.
        glb = glb.deepCopy();
      }
      ((AnnotatedArrayType) glb)
          .setComponentType(
              lambdaParameterPartsGLB(
                  array1.getComponentType(), array2.getComponentType(), enclosing));
    } else if (glb.getKind() == TypeKind.DECLARED
        && type1 instanceof AnnotatedDeclaredType declared1
        && type2 instanceof AnnotatedDeclaredType declared2
        // The type arguments of a raw type are wildcards whose extends bound is the bound of the
        // type parameter.  That bound might be the raw type itself, as in `class C<E extends C>`,
        // so combining such type arguments would not terminate.
        && !declared1.isUnderlyingTypeRaw()
        && !declared2.isUnderlyingTypeRaw()
        // Likewise for `C<?>`, where `class C<E extends C<?>>`.
        && !isBeingCombined(enclosing, true, declared1, declared2)
        && types.isSameType(
            types.erasure(declared1.getUnderlyingType()),
            types.erasure(declared2.getUnderlyingType()))
        && types.isSameType(
            types.erasure(glb.getUnderlyingType()), types.erasure(declared1.getUnderlyingType()))) {
      List<AnnotatedTypeMirror> args1 = declared1.getTypeArguments();
      List<AnnotatedTypeMirror> args2 = declared2.getTypeArguments();
      if (args1.size() == args2.size()
          && args1.size() == ((AnnotatedDeclaredType) glb).getTypeArguments().size()) {
        if (glbIsArgument) {
          // Do not side-effect an argument.
          glb = glb.deepCopy();
        }
        AnnotatedDeclaredType glbDeclared = (AnnotatedDeclaredType) glb;
        List<AnnotatedTypeMirror> glbArgs = new ArrayList<>(glbDeclared.getTypeArguments());
        List<Integer> covariantIndexes = getTypeHierarchy().getCovariantArgIndexes(glbDeclared);
        enclosing.add(
            new CombinedPair(true, declared1.getUnderlyingType(), declared2.getUnderlyingType()));
        boolean changedArgs = false;
        for (int i = 0; i < glbArgs.size(); i++) {
          if (glbArgs.get(i) instanceof AnnotatedWildcardType glbArg
              && args1.get(i) instanceof AnnotatedWildcardType arg1
              && args2.get(i) instanceof AnnotatedWildcardType arg2
              && arg1.getUnderlyingType().getSuperBound() == null
              && arg2.getUnderlyingType().getSuperBound() == null) {
            // Each wildcard is `? extends X` or `?`.  The annotated extends bound of `?` is the
            // declared bound of the type parameter, which might be more permissive than the other
            // wildcard's extends bound.
            glbArg.setExtendsBound(
                lambdaParameterPartsGLB(arg1.getExtendsBound(), arg2.getExtendsBound(), enclosing));
          } else if (glbArgs.get(i) instanceof AnnotatedWildcardType glbArg
              && glbArg.getUnderlyingType().getSuperBound() != null
              && args1.get(i) instanceof AnnotatedWildcardType arg1
              && args2.get(i) instanceof AnnotatedWildcardType arg2
              && arg1.getUnderlyingType().getSuperBound() != null
              && arg2.getUnderlyingType().getSuperBound() != null) {
            // Each wildcard is `? super X`.  A type whose type argument is `? super X` is a subtype
            // of every type whose type argument is `? super Y` for a subtype Y of X, so the super
            // bound of the greatest lower bound is the least upper bound of the two super bounds.
            AnnotatedTypeMirror superLub =
                lambdaParameterPartsLUB(arg1.getSuperBound(), arg2.getSuperBound(), enclosing);
            // If the Java least upper bound differs from the Java super bound that annotatedGLB
            // chose, keep the latter, whose qualifiers belong to the Java type of `glb`.
            if (types.isSameType(
                superLub.getUnderlyingType(), glbArg.getSuperBound().getUnderlyingType())) {
              glbArg.setSuperBound(superLub);
            }
            // Likewise, the upper qualifiers of the greatest lower bound, which are those of the
            // extends bound, are the greatest lower bound of the two wildcards' upper qualifiers.
            // Otherwise, for `View<@Nullable ? super X>` and `View<@NonNull ? super X>`, the
            // result would depend on their order.
            AnnotatedTypeMirror extends1 = arg1.getExtendsBound();
            AnnotatedTypeMirror extends2 = arg2.getExtendsBound();
            // The extends bound of glbArg might be shared with an operand; do not side-effect it.
            AnnotatedTypeMirror glbExtends = glbArg.getExtendsBound().deepCopy();
            for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
              AnnotationMirror anno1 = extends1.getPrimaryAnnotationInHierarchy(top);
              AnnotationMirror anno2 = extends2.getPrimaryAnnotationInHierarchy(top);
              if (anno1 != null && anno2 != null) {
                AnnotationMirror upperGlb =
                    qualHierarchy.greatestLowerBoundShallow(
                        anno1, extends1.getUnderlyingType(), anno2, extends2.getUnderlyingType());
                if (upperGlb != null) {
                  glbExtends.replaceAnnotation(upperGlb);
                }
              }
            }
            glbArg.setExtendsBound(glbExtends);
          } else if (covariantIndexes.contains(i)
              && glbArgs.get(i).getKind() != TypeKind.WILDCARD
              && args1.get(i).getKind() != TypeKind.WILDCARD
              && args2.get(i).getKind() != TypeKind.WILDCARD) {
            // The type argument is @Covariant, so the type that is a subtype of both is the one
            // whose type argument is the greatest lower bound.
            glbArgs.set(i, lambdaParameterPartsGLB(args1.get(i), args2.get(i), enclosing));
            changedArgs = true;
          }
        }
        enclosing.remove(enclosing.size() - 1);
        if (changedArgs) {
          glbDeclared.setTypeArguments(glbArgs);
        }
      }
    }
    return glb;
  }

  /**
   * Returns the least upper bound of two parts of the declared parameter types of an explicitly
   * typed lambda, for {@link #lambdaParameterTypeFor} and {@link #lambdaParameterPartsGLB}. If one
   * operand is a subtype of the other, the result is a copy of the supertype. Otherwise, it is the
   * result of {@link AnnotatedTypes#leastUpperBound}, except that for each wildcard type argument
   * with a {@code super} bound, the {@code super} bound is the result of {@link
   * #lambdaParameterPartsGLB}, and the {@code extends} bound of each other wildcard type argument,
   * each type argument that the type hierarchy treats as {@link
   * org.checkerframework.framework.qual.Covariant}, and each array component type is the result of
   * this method. {@link AnnotatedTypes#leastUpperBound} combines the {@code super} bounds of
   * wildcards with the least upper bound and then replaces only their primary qualifiers by the
   * greatest lower bound, so for example the least upper bound of {@code View<? super String[]>}
   * and {@code View<? super @Nullable String[]>} would be {@code View<? super @Nullable String[]>}
   * rather than {@code View<? super String[]>}.
   *
   * <p>The result's Java type is the one that {@link AnnotatedTypes#leastUpperBound} chose: a
   * combined {@code super} bound replaces the bound of the result only if their Java types are the
   * same, and every other part is refined in place.
   *
   * @param type1 a part of a lambda parameter type
   * @param type2 a part of a lambda parameter type
   * @param enclosing the pairs of types whose type arguments are being combined; see {@link
   *     CombinedPair}. Side-effected during this call, but unchanged when it returns.
   * @return the least upper bound of {@code type1} and {@code type2}
   */
  private AnnotatedTypeMirror lambdaParameterPartsLUB(
      AnnotatedTypeMirror type1, AnnotatedTypeMirror type2, List<CombinedPair> enclosing) {
    // `leastUpperBound` can return a type that is not an upper bound, or can crash, even if one
    // operand is a subtype of the other.  Examples are two uses of a type variable, such as `E` and
    // `@Nullable E`, and two types whose type arguments are `X` and `? super Y`.
    if (isJavaAndAnnotatedSubtype(type1, type2)) {
      return type2.deepCopy();
    } else if (isJavaAndAnnotatedSubtype(type2, type1)) {
      return type1.deepCopy();
    }
    // The result is a new type, so it can be side-effected.
    AnnotatedTypeMirror lub = AnnotatedTypes.leastUpperBound(this, type1, type2);
    refineLambdaParameterPartsLUB(lub, type1, type2, enclosing);
    return lub;
  }

  /**
   * Side-effects {@code lub}, which is the result of {@link AnnotatedTypes#leastUpperBound} or a
   * part of such a result, so that it is the result of {@link #lambdaParameterPartsLUB} for {@code
   * type1} and {@code type2}.
   *
   * <p>{@link AnnotatedTypes#leastUpperBound} computes each array component type, each {@code
   * extends} bound of a wildcard type argument, and each other type argument as the least upper
   * bound of the corresponding parts of its operands. So this method refines those parts of {@code
   * lub} in place, together with the corresponding parts of {@code type1} and {@code type2}, rather
   * than computing their least upper bound again. If the Java type of an operand is a proper
   * subtype of that of {@code lub}, as {@code Child<X>} is of {@code CovView<X>}, then this method
   * uses the operand's supertype whose erasure is that of {@code lub}.
   *
   * @param lub the least upper bound of {@code type1} and {@code type2}, as computed by {@link
   *     AnnotatedTypes#leastUpperBound}; side-effected by this method
   * @param type1 a part of a lambda parameter type
   * @param type2 a part of a lambda parameter type
   * @param enclosing the pairs of types whose type arguments are being combined; if it contains the
   *     Java types of {@code type1} and {@code type2}, viewed as {@code lub}'s class, this method
   *     does not refine {@code lub}. Side-effected during this call, but unchanged when it returns.
   */
  private void refineLambdaParameterPartsLUB(
      AnnotatedTypeMirror lub,
      AnnotatedTypeMirror type1,
      AnnotatedTypeMirror type2,
      List<CombinedPair> enclosing) {
    if (lub instanceof AnnotatedArrayType lubArray
        && type1 instanceof AnnotatedArrayType arrayType1
        && type2 instanceof AnnotatedArrayType arrayType2) {
      refineLambdaParameterPartsLUB(
          lubArray.getComponentType(),
          arrayType1.getComponentType(),
          arrayType2.getComponentType(),
          enclosing);
    } else if (lub instanceof AnnotatedDeclaredType lubDeclared
        && type1 instanceof AnnotatedDeclaredType
        && type2 instanceof AnnotatedDeclaredType
        // The type arguments of a raw type are wildcards whose extends bound is the bound of the
        // type parameter.  That bound might be the raw type itself, as in `class C<E extends C>`,
        // so combining such type arguments would not terminate.
        && !lubDeclared.isUnderlyingTypeRaw()
        // An operand whose Java type is a proper subtype of the least upper bound's, such as
        // `Child<X>` for `CovView<X>`, is viewed as the corresponding supertype, `CovView<X>`.
        && projectToErasureOf(type1, lubDeclared) instanceof AnnotatedDeclaredType declared1
        && projectToErasureOf(type2, lubDeclared) instanceof AnnotatedDeclaredType declared2
        && !declared1.isUnderlyingTypeRaw()
        && !declared2.isUnderlyingTypeRaw()
        // Likewise for `C<?>`, where `class C<E extends C<?>>`.
        && !isBeingCombined(enclosing, false, declared1, declared2)) {
      List<AnnotatedTypeMirror> args1 = declared1.getTypeArguments();
      List<AnnotatedTypeMirror> args2 = declared2.getTypeArguments();
      List<AnnotatedTypeMirror> lubArgs = lubDeclared.getTypeArguments();
      if (args1.size() != args2.size() || args1.size() != lubArgs.size()) {
        return;
      }
      List<Integer> covariantIndexes = getTypeHierarchy().getCovariantArgIndexes(lubDeclared);
      enclosing.add(
          new CombinedPair(false, declared1.getUnderlyingType(), declared2.getUnderlyingType()));
      for (int i = 0; i < lubArgs.size(); i++) {
        if (lubArgs.get(i) instanceof AnnotatedWildcardType lubArg
            && args1.get(i) instanceof AnnotatedWildcardType arg1
            && args2.get(i) instanceof AnnotatedWildcardType arg2) {
          boolean lubHasSuper = lubArg.getUnderlyingType().getSuperBound() != null;
          boolean arg1HasSuper = arg1.getUnderlyingType().getSuperBound() != null;
          boolean arg2HasSuper = arg2.getUnderlyingType().getSuperBound() != null;
          if (lubHasSuper && arg1HasSuper && arg2HasSuper) {
            // A type whose type argument is `? super X` is a supertype of a type whose type
            // argument is `? super Y` for every supertype Y of X, so the super bound of the least
            // upper bound is the greatest lower bound of the two super bounds.
            AnnotatedTypeMirror superGlb =
                lambdaParameterPartsGLB(arg1.getSuperBound(), arg2.getSuperBound(), enclosing);
            if (types.isSameType(
                superGlb.getUnderlyingType(), lubArg.getSuperBound().getUnderlyingType())) {
              lubArg.setSuperBound(superGlb);
            }
          } else if (!lubHasSuper && !arg1HasSuper && !arg2HasSuper) {
            refineLambdaParameterPartsLUB(
                lubArg.getExtendsBound(),
                arg1.getExtendsBound(),
                arg2.getExtendsBound(),
                enclosing);
          }
        } else if (covariantIndexes.contains(i)
            && lubArgs.get(i).getKind() != TypeKind.WILDCARD
            && args1.get(i).getKind() != TypeKind.WILDCARD
            && args2.get(i).getKind() != TypeKind.WILDCARD) {
          refineLambdaParameterPartsLUB(lubArgs.get(i), args1.get(i), args2.get(i), enclosing);
        }
      }
      enclosing.remove(enclosing.size() - 1);
    }
  }

  /**
   * Returns {@code type} viewed as its supertype whose erasure is the erasure of {@code target},
   * for {@link #refineLambdaParameterPartsLUB}. For example, if {@code type} is {@code Child<X>},
   * which extends {@code CovView<X>}, and {@code target} is a {@code CovView}, then the result is
   * {@code CovView<X>}, with the qualifiers of {@code type}.
   *
   * @param type a declared type whose erasure is a subtype of the erasure of {@code target}; not
   *     side-effected
   * @param target a declared type; not side-effected
   * @return {@code type} if it has the same erasure as {@code target}, otherwise the supertype of
   *     {@code type} whose erasure is that of {@code target}, or null if there is none
   */
  private @Nullable AnnotatedTypeMirror projectToErasureOf(
      AnnotatedTypeMirror type, AnnotatedDeclaredType target) {
    TypeMirror targetErasure = types.erasure(target.getUnderlyingType());
    if (types.isSameType(types.erasure(type.getUnderlyingType()), targetErasure)) {
      return type;
    }
    if (type.getKind() != TypeKind.DECLARED
        || ((AnnotatedDeclaredType) type).isUnderlyingTypeRaw()
        || !types.isSubtype(types.erasure(type.getUnderlyingType()), targetErasure)) {
      return null;
    }
    AnnotatedTypeMirror result = AnnotatedTypes.asSuper(this, type, target);
    if (result.getKind() != TypeKind.DECLARED
        || !types.isSameType(types.erasure(result.getUnderlyingType()), targetErasure)) {
      return null;
    }
    return result;
  }

  /**
   * Adds to {@code parts} each part of {@code instance} that corresponds to an occurrence of {@code
   * typeVariable} in {@code type}. For example, if {@code type} is {@code List<T>}, {@code
   * instance} is {@code List<@Nullable Object>}, and {@code typeVariable} is {@code T}, then this
   * method adds the type argument of {@code instance}.
   *
   * <p>The parameter types of an explicitly typed lambda are the same as the parameter types of the
   * functional method of its ground target type (JLS 15.27.3), so {@code instance} has the
   * structure of {@code type} at every position outside the occurrences of {@code typeVariable}.
   *
   * <p>This method records the variance of the position of each part. A type argument that is not a
   * wildcard is at an invariant position, unless the type hierarchy treats it as {@link
   * org.checkerframework.framework.qual.Covariant}, in which case it has the variance of the
   * enclosing type. The {@code extends} bound of a wildcard type argument has the variance of the
   * enclosing type, and its {@code super} bound has the opposite variance. The component type of an
   * array type has the variance of the array type, or is at an invariant position if arrays are
   * invariant ({@code -AinvariantArrays}). The enclosing type of an inner type, such as {@code
   * Outer<T>} in {@code Outer<T>.Inner}, has the variance of the type itself.
   *
   * <p>An occurrence of {@code typeVariable} that has a primary qualifier in some hierarchy, such
   * as {@code @Nullable T} in {@code List<@Nullable T>}, does not constrain the primary qualifier
   * of the ground type argument in that hierarchy, because substitution replaces the ground type
   * argument's primary qualifier there. It still constrains the rest of the ground type argument,
   * such as the qualifier on {@code String} in {@code View<@Nullable String>}, and its primary
   * qualifiers in the other hierarchies. So this method records the primary qualifiers of the
   * occurrence.
   *
   * @param type a type that might contain {@code typeVariable}
   * @param instance an annotated type whose underlying type is the underlying type of {@code type}
   *     with each occurrence of {@code typeVariable} replaced by some type
   * @param typeVariable a type variable
   * @param variance the variance of the position of {@code type}
   * @param parts the parts to which this method adds each part of {@code instance} that corresponds
   *     to an occurrence of {@code typeVariable} in {@code type}
   */
  private void addPartsAtTypeVariable(
      AnnotatedTypeMirror type,
      AnnotatedTypeMirror instance,
      TypeVariable typeVariable,
      ParameterPartVariance variance,
      List<ParameterPart> parts) {
    if (!((Type) type.getUnderlyingType()).contains((Type) typeVariable)) {
      // No part of `instance` corresponds to an occurrence of typeVariable.  Returning here also
      // avoids following the type arguments of a raw type, which are wildcards whose extends bound
      // is the bound of the type parameter.  That bound might be the raw type itself, as in `class
      // C<E extends C>`, so following them would not terminate.
      return;
    }
    if (types.isSameType(type.getUnderlyingType(), typeVariable)) {
      parts.add(new ParameterPart(instance, variance, type.getPrimaryAnnotations()));
      return;
    }
    switch (type.getKind()) {
      case DECLARED -> {
        if (instance.getKind() != TypeKind.DECLARED) {
          return;
        }
        AnnotatedDeclaredType declared = (AnnotatedDeclaredType) type;
        AnnotatedDeclaredType instanceDeclared = (AnnotatedDeclaredType) instance;
        List<AnnotatedTypeMirror> typeArgs = declared.getTypeArguments();
        List<AnnotatedTypeMirror> instanceTypeArgs = instanceDeclared.getTypeArguments();
        if (typeArgs.size() == instanceTypeArgs.size()) {
          List<Integer> covariantIndexes = getTypeHierarchy().getCovariantArgIndexes(declared);
          for (int i = 0; i < typeArgs.size(); i++) {
            AnnotatedTypeMirror typeArg = typeArgs.get(i);
            addPartsAtTypeVariable(
                typeArg,
                instanceTypeArgs.get(i),
                typeVariable,
                typeArg.getKind() == TypeKind.WILDCARD || covariantIndexes.contains(i)
                    ? variance
                    : ParameterPartVariance.INVARIANT,
                parts);
          }
        }
        // The type variable might occur in the enclosing type of an inner type, as in
        // `Outer<T>.Inner`.
        AnnotatedDeclaredType enclosing = declared.getEnclosingType();
        AnnotatedDeclaredType instanceEnclosing = instanceDeclared.getEnclosingType();
        if (enclosing != null && instanceEnclosing != null) {
          addPartsAtTypeVariable(enclosing, instanceEnclosing, typeVariable, variance, parts);
        }
      }
      case ARRAY -> {
        if (instance.getKind() == TypeKind.ARRAY) {
          addPartsAtTypeVariable(
              ((AnnotatedArrayType) type).getComponentType(),
              ((AnnotatedArrayType) instance).getComponentType(),
              typeVariable,
              checker.hasOption("invariantArrays") ? ParameterPartVariance.INVARIANT : variance,
              parts);
        }
      }
      case WILDCARD -> {
        if (instance.getKind() != TypeKind.WILDCARD) {
          return;
        }
        WildcardType wildcard = (WildcardType) type.getUnderlyingType();
        AnnotatedWildcardType annotatedWildcard = (AnnotatedWildcardType) type;
        AnnotatedWildcardType instanceWildcard = (AnnotatedWildcardType) instance;
        if (wildcard.getExtendsBound() != null) {
          addPartsAtTypeVariable(
              annotatedWildcard.getExtendsBound(),
              instanceWildcard.getExtendsBound(),
              typeVariable,
              variance,
              parts);
        }
        if (wildcard.getSuperBound() != null) {
          addPartsAtTypeVariable(
              annotatedWildcard.getSuperBound(),
              instanceWildcard.getSuperBound(),
              typeVariable,
              variance.flip(),
              parts);
        }
      }
      default -> {}
    }
  }

  /**
   * Returns a copy of {@code type} whose effective qualifiers are no greater than the effective
   * qualifiers of {@code upperBound}. For example, if {@code type} is {@code @Nullable Object} and
   * {@code upperBound} is {@code @NonNull Object}, then the result is {@code @NonNull Object}.
   *
   * <p>If {@code type} has a primary qualifier in a hierarchy, then the result's primary qualifier
   * is the greatest lower bound of it and the effective qualifier of {@code upperBound}. If {@code
   * type} has no primary qualifier in a hierarchy, as for an unannotated type variable {@code E},
   * then {@code type}'s effective qualifier is that of its upper bound. If it is not a subtype of
   * the effective qualifier of {@code upperBound}, then the result has their greatest lower bound
   * as its primary qualifier, as in {@code @NonNull E} when {@code E}'s upper bound is
   * {@code @Nullable}; otherwise the result has no primary qualifier in that hierarchy.
   *
   * @param type an annotated type
   * @param upperBound the upper bound of a type parameter that {@code type} instantiates
   * @return a copy of {@code type} whose effective qualifiers are no greater than the effective
   *     qualifiers of {@code upperBound}
   */
  private AnnotatedTypeMirror restrictToUpperBound(
      AnnotatedTypeMirror type, AnnotatedTypeMirror upperBound) {
    AnnotationMirrorSet boundAnnos =
        AnnotatedTypes.findEffectiveAnnotations(qualHierarchy, upperBound);
    AnnotationMirrorSet typeAnnos = AnnotatedTypes.findEffectiveAnnotations(qualHierarchy, type);
    TypeMirror typeUnderlying = type.getUnderlyingType();
    TypeMirror boundUnderlying = upperBound.getUnderlyingType();
    AnnotatedTypeMirror result = type.deepCopy();
    for (AnnotationMirror boundAnno : boundAnnos) {
      // A primary qualifier of `type` takes precedence over the effective qualifier of its bound.
      AnnotationMirror primaryAnno = type.getPrimaryAnnotationInHierarchy(boundAnno);
      AnnotationMirror anno =
          primaryAnno != null
              ? primaryAnno
              : qualHierarchy.findAnnotationInSameHierarchy(typeAnnos, boundAnno);
      if (anno == null) {
        continue;
      }
      if (primaryAnno == null
          && qualHierarchy.isSubtypeShallow(anno, typeUnderlying, boundAnno, boundUnderlying)) {
        // The type has no primary qualifier, and its upper bound is within upperBound.  Adding a
        // primary qualifier would also change the type's lower bound.
        continue;
      }
      AnnotationMirror glb =
          qualHierarchy.greatestLowerBoundShallow(anno, typeUnderlying, boundAnno, boundUnderlying);
      if (glb != null) {
        result.replaceAnnotation(glb);
      }
    }
    return result;
  }

  /**
   * Returns true if {@code type} is a subtype of the declared upper bound of {@code typeVariable},
   * nested qualifiers included.
   *
   * <p>If the declared upper bound refers to type parameters of {@code functionalType}, then this
   * method checks the bound in which {@code type} replaces {@code typeVariable} and the known
   * ground type argument replaces each other type parameter. For example, for {@code T extends
   * Comparable<T>}, it checks whether {@code type} is a subtype of {@code Comparable<type>}. If the
   * bound refers to another type parameter whose ground type argument is not yet known, then this
   * method returns true, because the bound cannot be checked.
   *
   * @param type a candidate ground type argument for {@code typeVariable}
   * @param typeVariable a type parameter of {@code functionalType}
   * @param functionalType the generic declaration of a functional interface, whose type arguments
   *     are its own type parameters, such as {@code Function<T, R>}
   * @param annotatedFunctionalType the target type whose ground type is being computed, an
   *     instantiation of {@code functionalType}
   * @param groundArgs the ground type arguments that are known so far, for type parameters of
   *     {@code functionalType}
   * @return true if {@code type} is within the declared upper bound of {@code typeVariable}
   */
  private boolean isWithinDeclaredBound(
      AnnotatedTypeMirror type,
      TypeVariable typeVariable,
      DeclaredType functionalType,
      AnnotatedDeclaredType annotatedFunctionalType,
      Map<TypeVariable, AnnotatedTypeMirror> groundArgs) {
    AnnotatedTypeMirror typeParameter = getAnnotatedType(typeVariable.asElement());
    if (!(typeParameter instanceof AnnotatedTypeVariable annotatedTypeParameter)) {
      return true;
    }
    AnnotatedTypeMirror upperBound = annotatedTypeParameter.getUpperBound();
    Type boundUnderlying = (Type) upperBound.getUnderlyingType();
    List<? extends TypeMirror> typeParams = functionalType.getTypeArguments();
    List<AnnotatedTypeMirror> annotatedArgs = annotatedFunctionalType.getTypeArguments();
    Map<TypeVariable, AnnotatedTypeMirror> substitution = new HashMap<>();
    for (int i = 0; i < typeParams.size(); i++) {
      TypeVariable typeParam = (TypeVariable) typeParams.get(i);
      if (!boundUnderlying.contains((Type) typeParam)) {
        continue;
      }
      AnnotatedTypeMirror arg;
      if (types.isSameType(typeParam, typeVariable)) {
        arg = type;
      } else {
        arg = groundArgs.get(typeParam);
        if (arg == null && i < annotatedArgs.size()) {
          arg = annotatedArgs.get(i);
        }
      }
      if (arg == null || arg.getKind() == TypeKind.WILDCARD) {
        // The ground type argument is not known yet.
        return true;
      }
      substitution.put(typeParam, arg);
    }
    if (!substitution.isEmpty()) {
      upperBound = getTypeVarSubstitutor().substitute(substitution, upperBound);
    }
    return getTypeHierarchy().isSubtype(type, upperBound);
  }

  /**
   * Returns true if {@code typeVariable} occurs in one of {@code paramTypes}, as {@code T} does in
   * {@code T} and in {@code List<T>}. If {@code paramTypes} are the parameter types of the
   * functional method that a lambda implements, then the parameter types of the lambda constrain
   * the ground type argument for {@code typeVariable} (JLS 18.5.3).
   *
   * @param paramTypes the parameter types of a method, as computed by {@link
   *     #functionalMethodParameterTypes}
   * @param typeVariable a type variable
   * @return true if {@code typeVariable} occurs in one of {@code paramTypes}
   */
  private static boolean containsTypeVariable(
      List<AnnotatedTypeMirror> paramTypes, TypeVariable typeVariable) {
    for (AnnotatedTypeMirror paramType : paramTypes) {
      if (((Type) paramType.getUnderlyingType()).contains((Type) typeVariable)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the annotated parameter types of {@code method}, as a member of {@code functionalType}.
   * An occurrence of a type parameter of {@code functionalType} in the result has a primary
   * qualifier only if the declaration of {@code method} writes one there, as in {@code
   * List<@Nullable T>}.
   *
   * @param method a method of {@code functionalType}, possibly inherited from a superinterface
   * @param functionalType the generic declaration of a functional interface, whose type arguments
   *     are its own type parameters, such as {@code Function<T, R>}
   * @return the parameter types of {@code method}, in terms of the type parameters of {@code
   *     functionalType}
   */
  private List<AnnotatedTypeMirror> functionalMethodParameterTypes(
      ExecutableElement method, DeclaredType functionalType) {
    // The method might be inherited from a superinterface, so view it as a member of
    // functionalType to express its parameter types in terms of functionalType's type parameters.
    // The type arguments of `toAnnotatedType(functionalType, false)` are unannotated type
    // variables, so substitution keeps exactly the primary qualifiers written on the occurrences.
    AnnotatedDeclaredType declaration =
        (AnnotatedDeclaredType) toAnnotatedType(functionalType, false);
    return AnnotatedTypes.asMemberOf(types, this, declaration, method).getParameterTypes();
  }

  /**
   * Returns javac's ground target type for {@code tree}, as an instantiation of {@code
   * functionalType}.
   *
   * <p>The ground target type is the parameterization of the target's functional interface that has
   * no wildcard type arguments. For example, the ground target type of {@code Supplier<? extends
   * String>} is {@code Supplier<String>}.
   *
   * <p>If {@code tree}'s target is an intersection type, as in {@code (Serializable & Supplier<?
   * extends String>) () -> ""}, then javac's type for {@code tree} is an intersection type. This
   * method returns the bound of that intersection type that instantiates {@code functionalType}.
   *
   * @see "JLS 9.9"
   * @param tree a lambda or a method reference
   * @param functionalType the functional interface type that is the target of {@code tree}, or the
   *     bound of {@code tree}'s target that is a functional interface
   * @return javac's ground target type of {@code tree}, as an instantiation of {@code
   *     functionalType}
   * @throws BugInCF if javac's type for {@code tree} is an intersection type and none of its bounds
   *     instantiates {@code functionalType}
   */
  private DeclaredType groundTargetJavaType(Tree tree, DeclaredType functionalType) {
    TypeMirror javaType = TreeUtils.typeOf(tree);
    if (javaType.getKind() != TypeKind.INTERSECTION) {
      return (DeclaredType) javaType;
    }
    // javac's representation of an intersection type is also a DeclaredType, so casting
    // javaType to DeclaredType would not fail.  But the type arguments of that DeclaredType are
    // not those of functionalType, so makeGroundTargetType would crash.
    IntersectionType intersection = (IntersectionType) javaType;
    TypeMirror erasedFunctionalType = types.erasure(functionalType);
    for (TypeMirror bound : intersection.getBounds()) {
      if (types.isSameType(types.erasure(bound), erasedFunctionalType)) {
        return (DeclaredType) bound;
      }
    }
    throw new BugInCF(
        "No bound of %s is an instantiation of %s, for tree %s", javaType, functionalType, tree);
  }

  /**
   * A functional interface type and its function type.
   *
   * @param functionalInterfaceType the functional interface type
   * @param functionType the type of the single method declared in {@code functionalInterfaceType},
   *     adapted as if it were invoked using the functional interface as the receiver expression
   */
  public record FnInterfaceAndType(
      AnnotatedTypeMirror functionalInterfaceType, AnnotatedExecutableType functionType) {}

  /**
   * Returns the AnnotatedDeclaredType for the FunctionalInterface from the assignment context of
   * the method reference or lambda expression, which might be a variable assignment, a method call,
   * or a cast.
   *
   * <p>The assignment context is not always correct, so we must search up the AST. It will
   * recursively search for lambdas nested in lambdas.
   *
   * <p>If the target is an intersection type, the result is the bound that declares or inherits the
   * functional interface method. That bound need not be the first bound that is a functional
   * interface. For example, for {@code (A & B<String>) () -> ""}, where {@code A} declares {@code
   * Object get()} and {@code B<T>} declares {@code T get()}, the function type is that of {@code
   * B.get}.
   *
   * @param tree the tree of the lambda or method reference
   * @return the functional interface type or a type argument from a raw type
   */
  private AnnotatedTypeMirror getFunctionalInterfaceType(Tree tree) {
    TreePath parentPath = getPath(tree).getParentPath();
    Tree parentTree = parentPath.getLeaf();
    switch (parentTree.getKind()) {
      case PARENTHESIZED -> {
        return getFunctionalInterfaceType(parentTree);
      }
      case TYPE_CAST -> {
        TypeCastTree cast = (TypeCastTree) parentTree;
        assertIsFunctionalInterface(trees.getTypeMirror(getPath(cast.getType())), parentTree, tree);
        AnnotatedTypeMirror castATM = getAnnotatedType(cast.getType());
        if (castATM.getKind() == TypeKind.INTERSECTION) {
          AnnotatedIntersectionType itype = (AnnotatedIntersectionType) castATM;
          // Return the bound that declares or inherits the functional method.  It is not
          // necessarily the first bound that is a functional interface:  in
          // `(Wide & Narrow<String>) () -> ""`, where `Wide` declares `Object get()` and
          // `Narrow<T>` declares `T get()`, the functional method is `Narrow.get`, whose return
          // type is more specific.  A bound that is a marker interface, such as `Serializable`,
          // never declares or inherits the functional method.
          ExecutableElement fnElement =
              TreeUtils.findFunction(TreeUtils.withoutParens(cast.getExpression()), processingEnv);
          TypeMirror erasedFnOwner = types.erasure(fnElement.getEnclosingElement().asType());
          for (AnnotatedTypeMirror t : itype.directSupertypes()) {
            if (types.isSubtype(types.erasure(t.getUnderlyingType()), erasedFnOwner)) {
              return t;
            }
          }
          // We should never reach here: the functional interface method is a member of the
          // intersection type, so one of its bounds declares or inherits it.
          throw new BugInCF(
              "Expected a bound of the type of a cast tree to declare or inherit %s."
                  + " Found type: %s for tree: %s in lambda tree: %s",
              fnElement, castATM, cast, tree);
        }
        return castATM;
      }
      case NEW_CLASS -> {
        NewClassTree newClass = (NewClassTree) parentTree;
        int indexOfLambda = newClass.getArguments().indexOf(tree);
        ParameterizedExecutableType con = this.constructorFromUse(newClass);
        AnnotatedTypeMirror constructorParam =
            AnnotatedTypes.getAnnotatedTypeMirrorOfParameter(
                con.executableType, newClass, indexOfLambda);
        assertIsFunctionalInterface(constructorParam.getUnderlyingType(), parentTree, tree);
        return constructorParam;
      }
      case NEW_ARRAY -> {
        NewArrayTree newArray = (NewArrayTree) parentTree;
        AnnotatedArrayType newArrayATM = getAnnotatedType(newArray);
        AnnotatedTypeMirror elementATM = newArrayATM.getComponentType();
        assertIsFunctionalInterface(elementATM.getUnderlyingType(), parentTree, tree);
        return elementATM;
      }
      case METHOD_INVOCATION -> {
        MethodInvocationTree method = (MethodInvocationTree) parentTree;
        int index = method.getArguments().indexOf(tree);
        ParameterizedExecutableType exe = this.methodFromUse(method);
        AnnotatedTypeMirror param =
            AnnotatedTypes.getAnnotatedTypeMirrorOfParameter(exe.executableType, method, index);
        assertIsFunctionalInterface(param.getUnderlyingType(), parentTree, tree);
        return param;
      }
      case VARIABLE -> {
        VariableTree varTree = (VariableTree) parentTree;
        assertIsFunctionalInterface(TreeUtils.typeOf(varTree), parentTree, tree);
        return getAnnotatedTypeFromTypeTree(varTree.getType());
      }
      case ASSIGNMENT -> {
        AssignmentTree assignmentTree = (AssignmentTree) parentTree;
        assertIsFunctionalInterface(TreeUtils.typeOf(assignmentTree), parentTree, tree);
        return getAnnotatedType(assignmentTree.getVariable());
      }
      case RETURN -> {
        Tree enclosing = TreePathUtil.enclosingMethodOrLambda(getPath(parentTree));
        if (enclosing instanceof MethodTree enclosingMethod) {
          return getAnnotatedType(enclosingMethod.getReturnType());
        } else {
          LambdaExpressionTree enclosingLambda = (LambdaExpressionTree) enclosing;
          AnnotatedExecutableType methodExe = getFunctionTypeFromTree(enclosingLambda);
          return methodExe.getReturnType();
        }
      }
      case LAMBDA_EXPRESSION -> {
        LambdaExpressionTree enclosingLambda = (LambdaExpressionTree) parentTree;
        AnnotatedExecutableType methodExe = getFunctionTypeFromTree(enclosingLambda);
        return methodExe.getReturnType();
      }
      case CONDITIONAL_EXPRESSION -> {
        // The target type of an operand of a poly conditional expression is the target type of the
        // conditional expression.  It is not the least upper bound of the types of the operands:
        // the type of an operand that is a lambda or method reference has only default qualifiers.
        return getFunctionalInterfaceType(parentTree);
      }
      case CASE -> {
        // Get the functional interface type of the whole switch expression.
        Tree switchTree = parentPath.getParentPath().getLeaf();
        return getFunctionalInterfaceType(switchTree);
      }
      case YIELD -> {
        TreePath pathToCase = TreePathUtil.pathTillOfKind(parentPath, Kind.CASE);
        return getFunctionalInterfaceType(pathToCase.getParentPath().getLeaf());
      }
      default ->
          throw new BugInCF(
              "Could not find functional interface from assignment context. "
                  + "Unexpected tree type: "
                  + parentTree.getKind()
                  + " For lambda tree: "
                  + tree);
    }
  }

  /**
   * Throws an exception if the type is not a functional interface.
   *
   * @param typeMirror a type that must be a functional interface
   * @param contextTree the tree that has the given type; used only for diagnostic messages
   * @param tree a lambda tree that encloses {@code contextTree}; used only for diagnostic messages
   */
  private void assertIsFunctionalInterface(TypeMirror typeMirror, Tree contextTree, Tree tree) {
    if (typeMirror.getKind() == TypeKind.WILDCARD) {
      // Ignore wildcards, because they are type arguments from raw types.
      return;
    }
    Type type = (Type) typeMirror;
    if (TypesUtils.isFunctionalInterface(type, processingEnv)) {
      return;
    }

    if (type.getKind() == TypeKind.INTERSECTION) {
      IntersectionType itype = (IntersectionType) type;
      for (TypeMirror t : itype.getBounds()) {
        if (TypesUtils.isFunctionalInterface(t, processingEnv)) {
          // As long as any of the bounds is a functional interface, we should be fine.
          return;
        }
      }
    }

    throw new BugInCF(
        "Expected the type of %s tree in assignment context to be a functional interface. "
            + "Found type: %s for tree: %s in lambda tree: %s",
        contextTree.getKind(), type, contextTree, tree);
  }

  /**
   * Creates the ground target type of the functional interface.
   *
   * <p>Basically, it replaces the wildcards with their bounds doing a capture conversion like glb
   * for extends bounds. The ground target type of a raw functional interface type is its erasure,
   * so that its function type is erased too.
   *
   * @see "JLS 9.9"
   * @param functionalType the functional interface type
   * @param groundTargetJavaType the Java type as found by javac
   * @param explicitlyTypedLambda an explicitly typed lambda whose target is {@code functionalType}
   *     or has {@code functionalType} as a bound, or null if {@code functionalType} is the target
   *     of an implicitly typed lambda or of a method reference
   * @param lambdaMethod the method of {@code functionalType} that {@code explicitlyTypedLambda}
   *     implements; used only if {@code explicitlyTypedLambda} is non-null
   * @return the grounded functional type
   */
  private AnnotatedDeclaredType makeGroundTargetType(
      AnnotatedDeclaredType functionalType,
      DeclaredType groundTargetJavaType,
      @Nullable LambdaExpressionTree explicitlyTypedLambda,
      ExecutableElement lambdaMethod) {
    if (TypesUtils.isRaw(groundTargetJavaType)) {
      // JLS 9.9: "The function type of the raw type of a generic functional interface I<...>
      // is the erasure of the function type of the generic functional interface I<...>."
      // Returning the erasure is enough to erase the function type, because
      // AnnotatedTypes.asMemberOf erases a member that is accessed through a raw receiver.
      return functionalType.getErased();
    }
    if (functionalType.getTypeArguments().isEmpty()) {
      return functionalType;
    }

    // This is the declared type of the functional type meaning that the type arguments are the
    // type parameters.
    DeclaredType declaredType =
        (DeclaredType) functionalType.getUnderlyingType().asElement().asType();
    Map<TypeVariable, AnnotatedTypeMirror> typeVarToTypeArg =
        new HashMap<>(functionalType.getTypeArguments().size());
    // For each type argument whose ground type argument comes from the parameter types of
    // explicitlyTypedLambda, a map from its index to the corresponding parts of those types.
    Map<Integer, List<ParameterPart>> lambdaParts = new LinkedHashMap<>();
    // Like `lambdaParts`, but for each type argument whose ground type argument comes from
    // groundSuperWildcardFromJavac.
    Map<Integer, List<ParameterPart>> fallbackParts = new LinkedHashMap<>();
    // The parameter types of lambdaMethod as a member of declaredType, and the declared parameter
    // types of explicitlyTypedLambda.  Each is computed when first needed, and then reused for
    // every type argument.
    List<AnnotatedTypeMirror> functionalParamTypes = null;
    List<AnnotatedTypeMirror> lambdaParamTypes = null;
    for (int i = 0; i < functionalType.getTypeArguments().size(); i++) {
      TypeVariable typeVariable = (TypeVariable) declaredType.getTypeArguments().get(i);
      AnnotatedTypeMirror argType = functionalType.getTypeArguments().get(i);
      if (argType.getKind() == TypeKind.WILDCARD) {
        AnnotatedWildcardType wildcardType = (AnnotatedWildcardType) argType;

        TypeMirror wildcardUbType = wildcardType.getExtendsBound().getUnderlyingType();

        if (wildcardType.isTypeArgOfRawType()) {
          // Keep the type arguments from raw types so that it is ignored by later
          // subtyping and containment checks.
          typeVarToTypeArg.put(typeVariable, wildcardType);
        } else if (isExtendsWildcard(wildcardType)) {
          TypeMirror correctArgType = groundTargetJavaType.getTypeArguments().get(i);

          final AnnotatedTypeMirror newArg;
          if (types.isSameType(wildcardUbType, correctArgType)) {
            newArg = wildcardType.getExtendsBound().deepCopy();
          } else if (TypesUtils.isSameTypeModuloCaptures(wildcardUbType, correctArgType, types)) {
            // Keep the annotations on the bounds of the captured type variables, too.  This
            // includes the case where correctArgType is itself a captured type variable.
            newArg = this.toAnnotatedType(correctArgType, false);
            replaceAnnotations(wildcardType.getExtendsBound(), newArg);
          } else if (correctArgType.getKind() == TypeKind.TYPEVAR) {
            newArg = this.toAnnotatedType(correctArgType, false);
            AnnotatedTypeVariable newArgAsTypeVar = (AnnotatedTypeVariable) newArg;
            newArgAsTypeVar
                .getUpperBound()
                .replaceAnnotations(wildcardType.getExtendsBound().getPrimaryAnnotations());
            newArgAsTypeVar
                .getLowerBound()
                .replaceAnnotations(wildcardType.getSuperBound().getPrimaryAnnotations());
          } else {
            newArg = this.toAnnotatedType(correctArgType, false);
            newArg.replaceAnnotations(wildcardType.getExtendsBound().getPrimaryAnnotations());
          }
          // The bounds check below compares newArg, so newArg needs qualifiers in every place, such
          // as on `Number` in `Collection<? extends Number>`.
          addDefaultAnnotations(newArg);

          typeVarToTypeArg.put(typeVariable, newArg);
        } else {
          // The ground type argument is the lower bound (JLS 9.9), except for an explicitly typed
          // lambda whose parameter types contain the type variable.  For such a lambda, javac
          // infers the ground type argument from the lambda's parameter types (JLS 18.5.3), so
          // for `(Object x) -> x` whose target is `A<? super String>`, it is `Object`.  For any
          // other lambda or method reference, the lower bound is correct even if javac's type
          // argument differs, which it does when the Checker Framework and javac infer different
          // type arguments for an enclosing method invocation.
          AnnotatedTypeMirror superBound = wildcardType.getSuperBound();
          // Even if javac's type argument is the same Java type as the lower bound, the lambda's
          // parameter types determine the qualifiers of the ground type argument.  For example,
          // for `(List<@Nullable String> xs) -> {}` whose target is `C<? super String>`, where
          // `C<T extends @Nullable Object>` declares `void accept(List<T> xs)`, the ground type
          // argument is `@Nullable String`.
          // True if the type variable occurs in a parameter type of lambdaMethod, so that the
          // parameter types of explicitlyTypedLambda constrain the ground type argument.
          boolean constrainedByLambda = false;
          List<ParameterPart> parts = new ArrayList<>();
          AnnotatedTypeMirror lambdaParamType = null;
          if (explicitlyTypedLambda != null) {
            if (functionalParamTypes == null) {
              functionalParamTypes = functionalMethodParameterTypes(lambdaMethod, declaredType);
            }
            constrainedByLambda = containsTypeVariable(functionalParamTypes, typeVariable);
            if (constrainedByLambda) {
              if (lambdaParamTypes == null) {
                List<? extends VariableTree> lambdaParams = explicitlyTypedLambda.getParameters();
                lambdaParamTypes = new ArrayList<>(lambdaParams.size());
                for (VariableTree lambdaParam : lambdaParams) {
                  lambdaParamTypes.add(getAnnotatedType(lambdaParam));
                }
              }
              parts = lambdaParameterParts(functionalParamTypes, lambdaParamTypes, typeVariable);
              lambdaParamType = lambdaParameterTypeFor(parts, superBound);
            }
          }
          final AnnotatedTypeMirror newArg;
          if (constrainedByLambda) {
            if (lambdaParamType != null) {
              // The ground type argument is within the bound of the type parameter (JLS 18.5.3),
              // even if a lambda parameter accepts more values than the bound permits.
              lambdaParamType =
                  restrictToUpperBound(lambdaParamType, wildcardType.getExtendsBound());
            }
            // The greatest lower bound of several parts might not be expressible as a type.  Then
            // lambdaParamType might not be a subtype of each part, and the lambda's parameters
            // might accept the lower bound but not lambdaParamType.
            if (lambdaParamType != null
                && getTypeHierarchy().isSubtype(superBound, lambdaParamType)
                && (lambdaParametersAccept(parts, lambdaParamType)
                    || !lambdaParametersAccept(parts, superBound))) {
              // The ground type argument occurs in the type of a parameter of the functional
              // method, so it is the corresponding part of the declared type of the lambda
              // parameter, qualifiers included, restricted to the bound of the type parameter.  If
              // the type variable occurs in more than one parameter type, then
              // lambdaParameterTypeFor combines the corresponding parts according to the variance
              // of their positions.  Copying the qualifiers of the lower bound instead would be
              // wrong when the two underlying types differ:  for example, the Signedness Checker
              // gives `CharSequence` the qualifier `@UnknownSignedness`, which on `Object` means a
              // value whose signedness is unknown.  restrictToUpperBound changes only primary
              // qualifiers, so a nested qualifier might still violate the declared bound.  The
              // loop below checks the declared bound once every ground type argument is known.
              newArg = lambdaParamType;
              lambdaParts.put(i, parts);
            } else {
              // The lambda does not accept every value that the target permits, or it does not
              // accept lambdaParamType.  The declared bound of the type parameter might refer to
              // other type parameters, so groundFallbacks computes the ground type argument once
              // the others are known.
              fallbackParts.put(i, parts);
              continue;
            }
          } else {
            newArg = superBound;
          }
          typeVarToTypeArg.put(typeVariable, newArg);
        }
      } else {
        typeVarToTypeArg.put(typeVariable, argType);
      }
    }

    // Check that each ground type argument that comes from the lambda's parameter types is within
    // the declared bound of its type parameter.  A nested qualifier might violate the declared
    // bound, as `@Nullable` in `List<? extends @Nullable String>` does for `T extends List<?
    // extends @NonNull String>`.  The declared bound might refer to other type parameters, so this
    // check happens only once every ground type argument is known.  Replacing a ground type
    // argument that violates its bound changes the substitution for the other bounds, so check them
    // all again until none changes.
    //
    // A candidate can violate its bound only because of another candidate that is itself replaced.
    // So that the result does not depend on the order of the type parameters, a failing candidate
    // is replaced only if it still fails when every other failing candidate has been replaced.  If
    // every failing candidate would pass in that case, then they violate their bounds only
    // together, and all of them are replaced.
    //
    // A candidate can also make some other ground type argument, such as a fallback, violate its
    // declared bound.  If any bound is violated once no candidate violates its own bound, then
    // every remaining candidate is replaced.
    //
    // Each iteration but the last replaces at least one candidate, so the loop terminates.
    while (true) {
      // The choice of a fallback depends on the other ground type arguments, so compute the
      // fallbacks again whenever a candidate has been replaced.
      groundFallbacks(
          fallbackParts, functionalType, groundTargetJavaType, declaredType, typeVarToTypeArg);
      List<Integer> failing = new ArrayList<>();
      for (int i : lambdaParts.keySet()) {
        TypeVariable typeVariable = (TypeVariable) declaredType.getTypeArguments().get(i);
        AnnotatedTypeMirror arg = typeVarToTypeArg.get(typeVariable);
        assert arg != null : "@AssumeAssertion(nullness): the loop above grounds every type arg";
        if (!isWithinDeclaredBound(
            arg, typeVariable, declaredType, functionalType, typeVarToTypeArg)) {
          failing.add(i);
        }
      }
      if (failing.isEmpty()) {
        if (lambdaParts.isEmpty()
            || !violatesDeclaredBound(functionalType, declaredType, typeVarToTypeArg)) {
          break;
        }
        fallbackParts.putAll(lambdaParts);
        lambdaParts.clear();
        // The next iteration computes the fallbacks.
        continue;
      }
      // The ground type arguments if every failing candidate is replaced by its fallback.
      Map<TypeVariable, AnnotatedTypeMirror> trial = new HashMap<>(typeVarToTypeArg);
      Map<Integer, AnnotatedTypeMirror> fallbacks = new HashMap<>(failing.size());
      for (int i : failing) {
        List<ParameterPart> parts = lambdaParts.get(i);
        assert parts != null : "@AssumeAssertion(nullness): i was a key of lambdaParts";
        AnnotatedTypeMirror fallback =
            groundSuperWildcardFromJavac(
                i, functionalType, groundTargetJavaType, declaredType, typeVarToTypeArg, parts);
        fallbacks.put(i, fallback);
        trial.put((TypeVariable) declaredType.getTypeArguments().get(i), fallback);
      }
      List<Integer> toReplace = new ArrayList<>(failing.size());
      for (int i : failing) {
        TypeVariable typeVariable = (TypeVariable) declaredType.getTypeArguments().get(i);
        AnnotatedTypeMirror arg = typeVarToTypeArg.get(typeVariable);
        assert arg != null : "@AssumeAssertion(nullness): the loop above grounds every type arg";
        // `isWithinDeclaredBound` uses `arg` for `typeVariable` itself, and `trial` for the others.
        if (!isWithinDeclaredBound(arg, typeVariable, declaredType, functionalType, trial)) {
          toReplace.add(i);
        }
      }
      if (toReplace.isEmpty()) {
        toReplace = failing;
      }
      for (int i : toReplace) {
        AnnotatedTypeMirror fallback = fallbacks.get(i);
        assert fallback != null : "@AssumeAssertion(nullness): computed for every failing index";
        typeVarToTypeArg.put((TypeVariable) declaredType.getTypeArguments().get(i), fallback);
        List<ParameterPart> parts = lambdaParts.remove(i);
        assert parts != null : "@AssumeAssertion(nullness): i was a key of lambdaParts";
        fallbackParts.put(i, parts);
      }
    }

    // The ground functional type must be created using type variable substitution or else the
    // underlying type will not match the annotated type.
    AnnotatedDeclaredType groundFunctionalType =
        (AnnotatedDeclaredType)
            AnnotatedTypeMirror.createType(declaredType, this, functionalType.isDeclaration());
    initializeAtm(groundFunctionalType);
    groundFunctionalType =
        (AnnotatedDeclaredType)
            getTypeVarSubstitutor().substitute(typeVarToTypeArg, groundFunctionalType);
    groundFunctionalType.addAnnotations(functionalType.getPrimaryAnnotations());

    // When the groundTargetJavaType is different from the underlying type of functionalType
    // (other than by captured type variables), only the main annotations are copied.  Add
    // default annotations in places without annotations.
    addDefaultAnnotations(groundFunctionalType);
    return groundFunctionalType;
  }

  /**
   * Returns true if some ground type argument is not within the declared bound of its type
   * parameter.
   *
   * @param functionalType the functional interface type
   * @param declaredType the generic declaration of {@code functionalType}, whose type arguments are
   *     its own type parameters
   * @param groundArgs the ground type argument for every type parameter of {@code declaredType}
   * @return true if some ground type argument violates its declared bound
   */
  private boolean violatesDeclaredBound(
      AnnotatedDeclaredType functionalType,
      DeclaredType declaredType,
      Map<TypeVariable, AnnotatedTypeMirror> groundArgs) {
    for (TypeMirror typeParam : declaredType.getTypeArguments()) {
      TypeVariable typeVariable = (TypeVariable) typeParam;
      AnnotatedTypeMirror arg = groundArgs.get(typeVariable);
      // A ground type argument that is a wildcard comes from a raw type, so ignore it.
      if (arg != null
          && arg.getKind() != TypeKind.WILDCARD
          && !isWithinDeclaredBound(arg, typeVariable, declaredType, functionalType, groundArgs)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Side-effects {@code groundArgs} to contain the result of {@link #groundSuperWildcardFromJavac}
   * for each index in {@code fallbackParts}.
   *
   * <p>That result depends on the ground type arguments to which the declared bound of the type
   * parameter refers, some of which might themselves be computed by this method. So this method
   * computes all of them repeatedly, once per index, each time from the previous ground type
   * arguments. Thus, the result does not depend on the order of the type parameters.
   *
   * @param fallbackParts for each index of a type argument to ground, the parts of the lambda's
   *     declared parameter types that correspond to occurrences of the type parameter at that index
   * @param functionalType the functional interface type
   * @param groundTargetJavaType javac's ground target type, an instantiation of the generic
   *     declaration of {@code functionalType}
   * @param declaredType the generic declaration of {@code functionalType}, whose type arguments are
   *     its own type parameters
   * @param groundArgs the ground type arguments for type parameters of {@code declaredType}; it
   *     contains every one except possibly those at the indexes in {@code fallbackParts};
   *     side-effected by this method
   */
  private void groundFallbacks(
      Map<Integer, List<ParameterPart>> fallbackParts,
      AnnotatedDeclaredType functionalType,
      DeclaredType groundTargetJavaType,
      DeclaredType declaredType,
      Map<TypeVariable, AnnotatedTypeMirror> groundArgs) {
    for (int pass = 0; pass < fallbackParts.size(); pass++) {
      Map<TypeVariable, AnnotatedTypeMirror> newArgs = new HashMap<>();
      for (Map.Entry<Integer, List<ParameterPart>> entry : fallbackParts.entrySet()) {
        int index = entry.getKey();
        newArgs.put(
            (TypeVariable) declaredType.getTypeArguments().get(index),
            groundSuperWildcardFromJavac(
                index,
                functionalType,
                groundTargetJavaType,
                declaredType,
                groundArgs,
                entry.getValue()));
      }
      groundArgs.putAll(newArgs);
    }
  }

  /**
   * Returns the ground type argument for a {@code ? super} wildcard type argument of the target of
   * an explicitly typed lambda, when the lambda's parameter types do not supply it, because the
   * lambda does not accept every value that the target permits or because the corresponding part of
   * the lambda's parameter types violates the declared bound of the type parameter. The result is
   * javac's type argument, qualified so that, if the lambda does not accept every value that the
   * target permits, {@code BaseTypeVisitor} issues a {@code lambda.param} error.
   *
   * <p>If javac's type argument is the same Java type as the lower bound, then the result is the
   * lower bound, nested qualifiers included. If javac's type argument is a type variable, then the
   * result is that type variable, restricted to the upper bound of the wildcard. It has no primary
   * qualifiers if it is then a supertype of the lower bound, and otherwise it has the effective
   * qualifiers of the lower bound as its primary qualifiers.
   *
   * <p>Otherwise, javac's type argument is a supertype of the lower bound's underlying type. This
   * method uses the first suitable one of the types below. A type is suitable if it is a supertype
   * of the lower bound, it is within the declared bound of the type parameter, and the lambda's
   * parameters accept it if they accept the lower bound. The last condition matters when no single
   * type of javac's shape is a subtype of the types of two parameters.
   *
   * <p>If javac's type argument, with the primary qualifiers of the lower bound and default
   * qualifiers elsewhere, is suitable, then it is the result. This keeps the shape of javac's type
   * argument, such as {@code List<? extends String>} for the lower bound {@code List<String>}.
   * Otherwise, if javac's type argument with the qualifiers of the lower bound where their
   * positions correspond, as computed by {@link #adaptQualifiersToShape}, is suitable, then it is
   * the result. This keeps the shape of javac's type argument and the nested qualifiers of the
   * lower bound, such as {@code Map<? extends @Nullable String, ? extends String>} for the lower
   * bound {@code Map<@Nullable String, String>}. Otherwise, the result is the supertype of the
   * lower bound whose class is that of javac's type argument, which keeps the nested qualifiers of
   * the lower bound, such as {@code @Nullable} in {@code Consumer<? super ArrayList<@Nullable
   * String>>} when javac's type argument is {@code List<String>}. The type arguments of that
   * supertype come from the lower bound, so its Java type can differ from javac's type argument:
   * for example, it can be {@code List<String>} where javac's type argument is {@code List<?
   * extends String>}. In that case, the result is instead the type that {@link
   * #adaptQualifiersToShape} computed, even though it is not suitable, if it is a supertype of the
   * lower bound; but if the lambda's parameters accept the lower bound and not that type, this
   * happens only if the type parameter occurs in the return type of the functional method. Either
   * result, as a supertype of the lower bound, describes every value that the target permits, so
   * the check of the lambda's parameter is sound.
   *
   * @param index the index of the type argument
   * @param functionalType the functional interface type, whose type argument at {@code index} is a
   *     {@code ? super} wildcard
   * @param groundTargetJavaType javac's ground target type, an instantiation of the generic
   *     declaration of {@code functionalType}
   * @param declaredType the generic declaration of {@code functionalType}, whose type arguments are
   *     its own type parameters
   * @param groundArgs the ground type arguments that are known so far, for type parameters of
   *     {@code declaredType}
   * @param parts the parts of the lambda's declared parameter types that correspond to occurrences
   *     of the type parameter at {@code index}
   * @return the ground type argument at {@code index}
   */
  private AnnotatedTypeMirror groundSuperWildcardFromJavac(
      int index,
      AnnotatedDeclaredType functionalType,
      DeclaredType groundTargetJavaType,
      DeclaredType declaredType,
      Map<TypeVariable, AnnotatedTypeMirror> groundArgs,
      List<ParameterPart> parts) {
    AnnotatedWildcardType wildcardType =
        (AnnotatedWildcardType) functionalType.getTypeArguments().get(index);
    AnnotatedTypeMirror superBound = wildcardType.getSuperBound();
    TypeMirror correctArgType = groundTargetJavaType.getTypeArguments().get(index);
    if (TypesUtils.isSameTypeModuloCaptures(
        superBound.getUnderlyingType(), correctArgType, types)) {
      return superBound;
    }
    AnnotationMirrorSet superBoundAnnos =
        AnnotatedTypes.findEffectiveAnnotations(qualHierarchy, superBound);
    if (correctArgType.getKind() == TypeKind.TYPEVAR) {
      AnnotatedTypeMirror typeVarUse = unannotatedUse((TypeVariable) correctArgType);
      AnnotatedTypeMirror result = restrictToUpperBound(typeVarUse, wildcardType.getExtendsBound());
      if (getTypeHierarchy().isSubtype(superBound, result)) {
        return result;
      }
      typeVarUse.replaceAnnotations(superBoundAnnos);
      return restrictToUpperBound(typeVarUse, wildcardType.getExtendsBound());
    }
    AnnotatedTypeMirror javacArg = this.toAnnotatedType(correctArgType, false);
    javacArg.replaceAnnotations(superBoundAnnos);
    addDefaultAnnotations(javacArg);
    TypeVariable typeVariable = (TypeVariable) declaredType.getTypeArguments().get(index);
    boolean lowerBoundAccepted = lambdaParametersAccept(parts, superBound);
    Predicate<AnnotatedTypeMirror> isSuitable =
        candidate ->
            getTypeHierarchy().isSubtype(superBound, candidate)
                && isWithinDeclaredBound(
                    candidate, typeVariable, declaredType, functionalType, groundArgs)
                && (!lowerBoundAccepted || lambdaParametersAccept(parts, candidate));
    if (isSuitable.test(javacArg)) {
      return javacArg;
    }
    AnnotatedTypeMirror adaptedArg =
        adaptQualifiersToShape(this.toAnnotatedType(correctArgType, false), superBound);
    addDefaultAnnotations(adaptedArg);
    if (isSuitable.test(adaptedArg)) {
      return adaptedArg;
    }
    AnnotatedTypeMirror lowerBoundAsSuper =
        AnnotatedTypes.asSuper(this, superBound, this.toAnnotatedType(correctArgType, false));
    if (TypesUtils.isSameTypeModuloCaptures(
        lowerBoundAsSuper.getUnderlyingType(), correctArgType, types)) {
      return lowerBoundAsSuper;
    }
    // The type arguments of lowerBoundAsSuper are not those of javac's type argument.  Comparing
    // the lambda's result to such a type can crash, as when the result is a `Map<? extends
    // Serializable, String>` and lowerBoundAsSuper is `Map<String[], String>`.  So use adaptedArg,
    // unless that would be unsound, or would lead to a false positive `lambda.param` error when the
    // lambda's result is not compared to the ground type argument.
    boolean useAdaptedArg =
        getTypeHierarchy().isSubtype(superBound, adaptedArg)
            && (!lowerBoundAccepted
                || lambdaParametersAccept(parts, adaptedArg)
                || functionalMethodReturnTypeContains(declaredType, typeVariable));
    return useAdaptedArg ? adaptedArg : lowerBoundAsSuper;
  }

  /**
   * Returns true if {@code typeVariable} occurs in the return type of the functional method of
   * {@code functionalType}.
   *
   * @param functionalType the generic declaration of a functional interface, whose type arguments
   *     are its own type parameters, such as {@code Function<T, R>}
   * @param typeVariable a type parameter of {@code functionalType}
   * @return true if {@code typeVariable} occurs in the return type of the functional method
   */
  private boolean functionalMethodReturnTypeContains(
      DeclaredType functionalType, TypeVariable typeVariable) {
    // The method might be inherited from a superinterface, so view it as a member of
    // functionalType to express its return type in terms of functionalType's type parameters.
    ExecutableElement method = TypesUtils.findFunction(functionalType, processingEnv);
    ExecutableType methodType = (ExecutableType) types.asMemberOf(functionalType, method);
    return ((Type) methodType.getReturnType()).contains((Type) typeVariable);
  }

  /**
   * Returns {@code shape}, whose Java type is a supertype of the Java type of {@code source}, with
   * the qualifiers of {@code source} where their positions correspond. This keeps the wildcards of
   * {@code shape}. For example, if {@code shape} is {@code Map<? extends String, ? extends String>}
   * and {@code source} is {@code Map<@Nullable String, String>}, then the result is {@code Map<?
   * extends @Nullable String, ? extends String>}. The {@code extends} bound of a wildcard of {@code
   * shape} gets the qualifiers of the corresponding type argument of {@code source}, and so does
   * its {@code super} bound, as computed by {@link #adaptSuperBoundToShape}, as in {@code ?
   * super @Nullable String} for the type argument {@code @Nullable Object}. If the corresponding
   * type argument of {@code source} is itself a different {@code extends} wildcard, then the {@code
   * extends} bound of the wildcard of {@code shape} is adapted to that of {@code source}; if it is
   * a different {@code super} wildcard, then the wildcard of {@code shape} gets the qualifiers of
   * the {@code super} bound of {@code source}, as computed by {@link #adaptSuperBoundToShape}, and
   * the upper qualifiers of {@code source}, as in {@code @NonNull ? super String}. If {@code
   * source} is an array type and {@code shape} is a declared type, such as {@code Serializable},
   * then {@code shape} gets the primary qualifiers of {@code source}. If {@code source} is a type
   * variable and {@code shape} is not, then {@code shape} is adapted to the upper bound of {@code
   * source}, except that its primary qualifiers are the effective qualifiers of {@code source}. If
   * {@code source} is an intersection type, then {@code shape} is adapted to the first bound of
   * {@code source} whose Java type is a subtype of that of {@code shape}, except that its primary
   * qualifiers are those of {@code source}. Other positions keep the qualifiers of {@code shape},
   * if any.
   *
   * @param shape an annotated type whose Java type is a supertype of that of {@code source}; is
   *     side-effected
   * @param source an annotated type; not side-effected
   * @return {@code shape}, side-effected, or a copy of {@code source} if the two have the same Java
   *     type
   */
  private AnnotatedTypeMirror adaptQualifiersToShape(
      AnnotatedTypeMirror shape, AnnotatedTypeMirror source) {
    if (types.isSameType(shape.getUnderlyingType(), source.getUnderlyingType())) {
      return source.deepCopy();
    }
    if (source.getKind() == TypeKind.TYPEVAR && shape.getKind() != TypeKind.TYPEVAR) {
      // The Java type of shape is a supertype of that of the upper bound of source, which supplies
      // the nested qualifiers.  The primary qualifiers are the effective qualifiers of source,
      // which might have its own primary qualifiers, as `@NonNull E` does.
      AnnotationMirrorSet sourceAnnos =
          AnnotatedTypes.findEffectiveAnnotations(qualHierarchy, source);
      AnnotatedTypeMirror result =
          adaptQualifiersToShape(shape, ((AnnotatedTypeVariable) source).getUpperBound());
      result.replaceAnnotations(sourceAnnos);
      return result;
    }
    if (source instanceof AnnotatedIntersectionType sourceIntersection) {
      for (AnnotatedTypeMirror bound : sourceIntersection.getBounds()) {
        if (types.isSubtype(bound.getUnderlyingType(), shape.getUnderlyingType())) {
          AnnotatedTypeMirror result = adaptQualifiersToShape(shape, bound);
          result.replaceAnnotations(source.getPrimaryAnnotations());
          return result;
        }
      }
      return shape;
    }
    if (shape.getKind() == TypeKind.ARRAY && source.getKind() == TypeKind.ARRAY) {
      AnnotatedArrayType shapeArray = (AnnotatedArrayType) shape;
      shapeArray.replaceAnnotations(source.getPrimaryAnnotations());
      shapeArray.setComponentType(
          adaptQualifiersToShape(
              shapeArray.getComponentType(), ((AnnotatedArrayType) source).getComponentType()));
      return shape;
    }
    if (shape.getKind() == TypeKind.DECLARED && source.getKind() == TypeKind.ARRAY) {
      // A widening reference conversion from an array type to `Object`, `Cloneable`, or
      // `Serializable` keeps the reference, so it keeps the reference's qualifiers.
      shape.replaceAnnotations(source.getPrimaryAnnotations());
      return shape;
    }
    if (shape.getKind() != TypeKind.DECLARED || source.getKind() != TypeKind.DECLARED) {
      return shape;
    }
    AnnotatedDeclaredType shapeDeclared = (AnnotatedDeclaredType) shape;
    AnnotatedTypeMirror sourceAsShape = AnnotatedTypes.asSuper(this, source, shape);
    if (!(sourceAsShape instanceof AnnotatedDeclaredType sourceDeclared)) {
      return shape;
    }
    shapeDeclared.replaceAnnotations(sourceDeclared.getPrimaryAnnotations());
    if (shapeDeclared.isUnderlyingTypeRaw()
        || sourceDeclared.isUnderlyingTypeRaw()
        || !types.isSameType(
            types.erasure(shapeDeclared.getUnderlyingType()),
            types.erasure(sourceDeclared.getUnderlyingType()))) {
      return shape;
    }
    List<AnnotatedTypeMirror> shapeArgs = new ArrayList<>(shapeDeclared.getTypeArguments());
    List<AnnotatedTypeMirror> sourceArgs = sourceDeclared.getTypeArguments();
    if (shapeArgs.size() != sourceArgs.size()) {
      return shape;
    }
    for (int i = 0; i < shapeArgs.size(); i++) {
      AnnotatedTypeMirror shapeArg = shapeArgs.get(i);
      AnnotatedTypeMirror sourceArg = sourceArgs.get(i);
      if (shapeArg instanceof AnnotatedWildcardType shapeWildcard
          && sourceArg.getKind() != TypeKind.WILDCARD) {
        if (shapeWildcard.getUnderlyingType().getSuperBound() == null) {
          // `? extends X` or `?`, which contains sourceArg if its extends bound is a supertype of
          // sourceArg with the same qualifiers.
          shapeWildcard.setExtendsBound(
              adaptQualifiersToShape(shapeWildcard.getExtendsBound(), sourceArg));
        } else {
          // `? super X`, which contains sourceArg if X is a subtype of sourceArg, qualifiers
          // included.
          adaptSuperBoundToShape(shapeWildcard, sourceArg);
        }
      } else if (shapeArg instanceof AnnotatedWildcardType shapeWildcard
          && sourceArg instanceof AnnotatedWildcardType sourceWildcard
          && !types.isSameType(shapeArg.getUnderlyingType(), sourceArg.getUnderlyingType())) {
        if (shapeWildcard.getUnderlyingType().getSuperBound() == null
            && sourceWildcard.getUnderlyingType().getSuperBound() == null) {
          // `? extends X` contains `? extends Y` if X is a supertype of Y with the same qualifiers.
          shapeWildcard.setExtendsBound(
              adaptQualifiersToShape(
                  shapeWildcard.getExtendsBound(), sourceWildcard.getExtendsBound()));
        } else if (shapeWildcard.getUnderlyingType().getSuperBound() != null
            && sourceWildcard.getUnderlyingType().getSuperBound() != null) {
          // `? super X` contains `? super Y` if X is a subtype of Y, qualifiers included, and the
          // upper bound of `? super Y` is a subtype of that of `? super X`.  The upper bound has a
          // qualifier, as in `@NonNull ? super String`.
          adaptSuperBoundToShape(shapeWildcard, sourceWildcard.getSuperBound());
          AnnotatedTypeMirror shapeExtends = shapeWildcard.getExtendsBound().deepCopy();
          shapeExtends.replaceAnnotations(sourceWildcard.getExtendsBound().getPrimaryAnnotations());
          shapeWildcard.setExtendsBound(shapeExtends);
        }
      } else {
        shapeArgs.set(i, adaptQualifiersToShape(shapeArg, sourceArg));
      }
    }
    shapeDeclared.setTypeArguments(shapeArgs);
    return shape;
  }

  /**
   * Gives the {@code super} bound of {@code shapeWildcard} the qualifiers of {@code source}, for
   * {@link #adaptQualifiersToShape}. If the {@code super} bound is the same Java type as {@code
   * source}, then it becomes a copy of {@code source}, nested qualifiers included. Otherwise, its
   * Java type is a proper subtype of that of {@code source}, as when the {@code super} bound is
   * {@code String} and {@code source} is {@code @Nullable Object}, and it gets the effective
   * lower-bound qualifiers of {@code source} as its primary qualifiers. A {@code super} bound that
   * is a type variable, such as {@code E}, instead gets only the primary qualifiers of {@code
   * source}. For example, it becomes {@code @Nullable E} if {@code source} is {@code @Nullable
   * Object}, and it becomes {@code E} if {@code source} is an unannotated type variable that is the
   * upper bound of {@code E}.
   *
   * @param shapeWildcard a {@code ? super} wildcard; is side-effected
   * @param source a type whose Java type is a supertype of that of the {@code super} bound of
   *     {@code shapeWildcard}; not side-effected
   */
  private void adaptSuperBoundToShape(
      AnnotatedWildcardType shapeWildcard, AnnotatedTypeMirror source) {
    AnnotatedTypeMirror shapeSuperBound = shapeWildcard.getSuperBound();
    if (types.isSameType(shapeSuperBound.getUnderlyingType(), source.getUnderlyingType())) {
      shapeWildcard.setSuperBound(source.deepCopy());
    } else if (shapeSuperBound.getKind() == TypeKind.DECLARED
        || shapeSuperBound.getKind() == TypeKind.ARRAY) {
      shapeSuperBound.replaceAnnotations(
          AnnotatedTypes.findEffectiveLowerBoundAnnotations(qualHierarchy, source));
    } else if (shapeSuperBound.getKind() == TypeKind.TYPEVAR) {
      AnnotatedTypeMirror typeVarUse =
          unannotatedUse((TypeVariable) shapeSuperBound.getUnderlyingType());
      typeVarUse.replaceAnnotations(source.getPrimaryAnnotations());
      shapeWildcard.setSuperBound(typeVarUse);
    }
  }

  /**
   * Returns true if {@code type} should be captured.
   *
   * <p>{@code type} should be captured if all of the following are true:
   *
   * <ul>
   *   <li>{@code type} and {@code typeMirror} are both declared types.
   *   <li>{@code type}'s underlying type is not raw.
   *   <li>{@code type} has a wildcard as a type argument and {@code typeMirror} has a captured type
   *       variable as the corresponding type argument.
   * </ul>
   *
   * @param type annotated type that might need to be captured
   * @param typeMirror the capture of the underlying type of {@code type}
   * @return true if {@code type} should be captured
   */
  private boolean shouldCapture(AnnotatedTypeMirror type, TypeMirror typeMirror) {
    if (type.getKind() != TypeKind.DECLARED || typeMirror.getKind() != TypeKind.DECLARED) {
      return false;
    }

    AnnotatedDeclaredType uncapturedType = (AnnotatedDeclaredType) type;
    DeclaredType capturedTypeMirror = (DeclaredType) typeMirror;
    if (capturedTypeMirror.getTypeArguments().isEmpty()) {
      return false;
    }

    if (uncapturedType.isUnderlyingTypeRaw()) {
      return false;
    }

    for (AnnotatedTypeMirror typeArg : uncapturedType.getTypeArguments()) {
      if (AnnotatedTypes.isTypeArgOfRawType(typeArg)) {
        return false;
      }
    }

    if (capturedTypeMirror.getTypeArguments().size() != uncapturedType.getTypeArguments().size()) {
      throw new BugInCF(
          "Not the same number of type arguments: capturedTypeMirror: %s uncapturedType: %s",
          capturedTypeMirror, uncapturedType);
    }

    for (int i = 0; i < capturedTypeMirror.getTypeArguments().size(); i++) {
      TypeMirror capturedTypeArgTM = capturedTypeMirror.getTypeArguments().get(i);
      AnnotatedTypeMirror uncapturedTypeArg = uncapturedType.getTypeArguments().get(i);
      if (uncapturedTypeArg.getKind() == TypeKind.WILDCARD
          && (TypesUtils.isCapturedTypeVariable(capturedTypeArgTM)
              || capturedTypeArgTM.getKind() != TypeKind.WILDCARD)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns why the type arguments of the record pattern {@code recordPattern} cannot be inferred,
   * or null if they can be.
   *
   * @param recordPattern a {@code DeconstructionPatternTree} in the current compilation unit
   * @return why inference fails for {@code recordPattern}, or null
   */
  public RecordPatternTypeInference.@Nullable Failure getRecordPatternTypeInferenceFailure(
      Tree recordPattern) {
    TreePath path = getPath(recordPattern);
    if (path == null) {
      throw new BugInCF(
          "No path to record pattern %s", TreeUtils.toStringTruncated(recordPattern, 65));
    }
    return inferRecordPatternType(path).failure();
  }

  /**
   * Returns the annotated types of the record components of the record pattern {@code
   * recordPattern}, in declaration order. These are the types that the nested patterns of {@code
   * recordPattern} are matched against.
   *
   * @param recordPattern a {@code DeconstructionPatternTree}
   * @return the annotated types of the record components of {@code recordPattern}
   */
  public List<AnnotatedTypeMirror> getRecordPatternComponentTypes(Tree recordPattern) {
    TreePath path = getPath(recordPattern);
    List<AnnotatedTypeMirror> componentTypes =
        path == null
            ? getRecordComponentTypes(getDefaultRecordPatternType(recordPattern))
            : inferRecordPatternType(path).componentTypes();
    return CollectionsP.mapList(AnnotatedTypeMirror::deepCopy, componentTypes);
  }

  /**
   * Infers the type of the record pattern at {@code path}.
   *
   * @param path the path to a {@code DeconstructionPatternTree}
   * @return the result of inferring the type of the record pattern
   */
  private RecordPatternTypeInference.Result inferRecordPatternType(TreePath path) {
    Tree recordPattern = path.getLeaf();
    AnnotatedTypeMirror matchedType = recordPatternMatchedType(getTypeMatchedAgainstPattern(path));
    if (shouldCache && recordPatternTypeInferenceCache != null) {
      RecordPatternTypeInference.Result cached = recordPatternTypeInferenceCache.get(recordPattern);
      if (cached != null && isSameTypeAndAnnotations(cached.matchedType(), matchedType)) {
        return cached;
      }
    }
    RecordPatternTypeInference.Result result =
        new RecordPatternTypeInference(this, path).infer(matchedType);
    if (shouldCache) {
      if (recordPatternTypeInferenceCache == null) {
        recordPatternTypeInferenceCache = MapsP.createLruCache(getCacheSize());
      }
      recordPatternTypeInferenceCache.put(recordPattern, result);
    }
    return result;
  }

  /**
   * Returns the type of the values of {@code matchedType} that a record pattern can match. The
   * record pattern invokes the accessors of the record class on such a value, so the result
   * determines how the accessors' polymorphic qualifiers are resolved.
   *
   * <p>This implementation returns {@code matchedType} itself. A subclass overrides this method if
   * a record pattern rejects some values whatever their Java type; for example, a record pattern
   * does not match null (JLS 14.30.2).
   *
   * @param matchedType the type of the values that are matched against a record pattern
   * @return the type of the values of {@code matchedType} that a record pattern can match
   */
  protected AnnotatedTypeMirror recordPatternMatchedType(AnnotatedTypeMirror matchedType) {
    return matchedType;
  }

  /**
   * Returns the Java type of the record pattern {@code recordPattern}, with default annotations.
   *
   * @param recordPattern a {@code DeconstructionPatternTree}
   * @return the Java type of {@code recordPattern}, with default annotations
   */
  public AnnotatedDeclaredType getDefaultRecordPatternType(Tree recordPattern) {
    AnnotatedDeclaredType type =
        (AnnotatedDeclaredType) toAnnotatedType(TreeUtils.typeOf(recordPattern), false);
    addDefaultAnnotations(type);
    return type;
  }

  /**
   * Returns the annotated types of the record components of a record pattern whose type is {@code
   * patternType}, in declaration order. Each component type is the return type of the component's
   * accessor as a member of the capture of {@code patternType}, with polymorphic qualifiers
   * resolved: the type of an invocation of that accessor on a receiver of that captured type.
   *
   * <p>Unlike {@link #getRecordPatternComponentTypes}, this method does no inference: it uses
   * {@code patternType} as given.
   *
   * @param patternType the type of a record pattern
   * @return the annotated types of the record components
   */
  public List<AnnotatedTypeMirror> getRecordComponentTypes(AnnotatedDeclaredType patternType) {
    AnnotatedTypeMirror receiverType = applyCaptureConversion(patternType);
    TypeElement record = TypesUtils.getTypeElement(patternType.getUnderlyingType());
    assert record != null : "@AssumeAssertion(nullness): a record pattern's type is a record";
    List<AnnotatedTypeMirror> componentTypes = new ArrayList<>();
    for (RecordComponentElement component : record.getRecordComponents()) {
      ExecutableElement accessor = component.getAccessor();
      AnnotatedExecutableType accessorType =
          applyRecordTypesToAccessors(accessor, getAnnotatedType(accessor));
      AnnotatedExecutableType memberType =
          AnnotatedTypes.asMemberOf(types, this, receiverType, accessor, accessorType);
      resolvePolymorphicQualifiersWithReceiver(receiverType, memberType);
      componentTypes.add(memberType.getReturnType());
    }
    return componentTypes;
  }

  /**
   * Resolves the polymorphic qualifiers of {@code type}, the type of a method that is invoked, with
   * no arguments, on a receiver of type {@code receiverType}. This implementation does nothing.
   *
   * @param receiverType the type of the receiver of the invocation
   * @param type the type of a method that has no parameters; is side-effected by this method
   */
  protected void resolvePolymorphicQualifiersWithReceiver(
      AnnotatedTypeMirror receiverType, AnnotatedExecutableType type) {}

  /**
   * Returns true if the pattern at index {@code index} of the record pattern {@code recordPattern}
   * is a type pattern that is unconditional (JLS 14.30.3) for the Java type of the record component
   * that it is matched against.
   *
   * @param recordPattern a {@code DeconstructionPatternTree}
   * @param index the index of a pattern nested in {@code recordPattern}
   * @return true if the pattern at {@code index} is a type pattern that is unconditional for the
   *     type of its record component
   */
  public boolean isUnconditionalNestedTypePattern(Tree recordPattern, int index) {
    Tree nestedPattern = DeconstructionPatternUtils.getNestedPatterns(recordPattern).get(index);
    if (!(nestedPattern instanceof BindingPatternTree bindingPattern)) {
      return false;
    }
    // Use the Java type of the record pattern, not the qualified type that
    // `RecordPatternTypeInference` infers, whose type arguments can be more specific than the type
    // arguments written in the record pattern.  The type of a record component is its type in the
    // capture of the record pattern's type (JLS 14.30.1 and 4.5.2).
    DeclaredType capturedPatternType =
        (DeclaredType) types.capture(TreeUtils.typeOf(recordPattern));
    TypeElement record = TypesUtils.getTypeElement(capturedPatternType);
    assert record != null : "@AssumeAssertion(nullness): a record pattern's type is a record";
    ExecutableElement accessor = record.getRecordComponents().get(index).getAccessor();
    TypeMirror componentType =
        ((ExecutableType) types.asMemberOf(capturedPatternType, accessor)).getReturnType();
    return TypesUtils.isErasedSubtype(
        componentType, TreeUtils.typeOf(bindingPattern.getVariable()), types);
  }

  /**
   * Returns true if {@code type1} and {@code type2} have the same underlying type and the same
   * annotations.
   *
   * @param type1 a type
   * @param type2 a type
   * @return true if {@code type1} and {@code type2} have the same underlying type and the same
   *     annotations
   */
  private boolean isSameTypeAndAnnotations(AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
    // `AnnotatedTypeMirror#equals` compares underlying types by reference, but the type of an
    // expression, such as a method invocation, can be a new javac type each time it is computed.
    // For example, in `l.stream().map(x -> switch (box(x)) { case Box(var t) -> t; })`, the type
    // of `box(x)` is a different javac type each time it is computed.
    return types.isSameType(type1.getUnderlyingType(), type2.getUnderlyingType())
        && ANNOTATION_EQUALITY_COMPARER.visit(type1, type2, null);
  }

  /**
   * Returns the annotated type of the record component that the pattern declaring {@code
   * bindingVariable} is matched against, or null if that pattern is not nested in a record pattern
   * or {@code bindingVariable} is not in the current compilation unit.
   *
   * @param bindingVariable a binding variable
   * @return the annotated type of the record component that the pattern declaring {@code
   *     bindingVariable} is matched against, or null
   */
  public @Nullable AnnotatedTypeMirror getRecordComponentTypeOfBindingVariable(
      VariableTree bindingVariable) {
    TreePath path = getPath(bindingVariable);
    if (path == null) {
      return null;
    }
    TreePath bindingPatternPath = path.getParentPath();
    if (!TreeUtils.isDeconstructionPatternTree(bindingPatternPath.getParentPath().getLeaf())) {
      return null;
    }
    return getTypeMatchedAgainstPattern(bindingPatternPath);
  }

  /**
   * Returns the annotated type of the values that the pattern at {@code patternPath} is matched
   * against.
   *
   * @param patternPath the path to a pattern
   * @return the annotated type of the values that the pattern is matched against
   */
  private AnnotatedTypeMirror getTypeMatchedAgainstPattern(TreePath patternPath) {
    Tree pattern = patternPath.getLeaf();
    TreePath parentPath = patternPath.getParentPath();
    Tree parent = parentPath.getLeaf();
    if (parent instanceof InstanceOfTree instanceofTree) {
      return getAnnotatedType(instanceofTree.getExpression());
    } else if (TreeUtils.isDeconstructionPatternTree(parent)) {
      int index = DeconstructionPatternUtils.getNestedPatterns(parent).indexOf(pattern);
      return inferRecordPatternType(parentPath).componentTypes().get(index).deepCopy();
    } else if (PatternCaseLabelUtils.isPatternCaseLabelTree(parent)) {
      return getAnnotatedType(TreePathUtil.switchSelectorOfCaseLabel(parentPath));
    }
    throw new BugInCF(
        "Unexpected parent of pattern %s: %s",
        TreeUtils.toStringTruncated(pattern, 65), TreeUtils.toStringTruncated(parent, 65));
  }

  /**
   * Applies capture conversion to {@code typeToCapture}.
   *
   * <p>Capture conversion is the process of converting wildcards in a parameterized type to fresh
   * type variables. See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-5.html#jls-5.1.10">JLS 5.1.10</a>
   * for details.
   *
   * <p>If {@code typeToCapture} is not a declared type or if it does not have any wildcard type
   * arguments, this method returns {@code typeToCapture}.
   *
   * @param typeToCapture type to capture
   * @return the result of applying capture conversion to {@code typeToCapture}
   */
  public AnnotatedTypeMirror applyCaptureConversion(AnnotatedTypeMirror typeToCapture) {
    TypeMirror capturedTypeMirror = types.capture(typeToCapture.getUnderlyingType());
    return applyCaptureConversion(typeToCapture, capturedTypeMirror);
  }

  /**
   * Applies capture conversion to {@code type}.
   *
   * <p>Capture conversion is the process of converting wildcards in a parameterized type to fresh
   * type variables. See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-5.html#jls-5.1.10">JLS 5.1.10</a>
   * for details.
   *
   * <p>If {@code type} is not a declared type or if it does not have any wildcard type arguments,
   * this method returns {@code type}.
   *
   * @param type type to capture
   * @param typeMirror the result of applying capture conversion to the underlying type of {@code
   *     type}; it is used as the underlying type of the returned type
   * @return the result of applying capture conversion to {@code type}
   */
  public AnnotatedTypeMirror applyCaptureConversion(
      AnnotatedTypeMirror type, TypeMirror typeMirror) {

    // If the type contains type arguments of raw types, don't capture, but mark all
    // wildcards that should have been captured as "raw" before it is returned.
    if (typeMirror.getKind() == TypeKind.DECLARED && type.getKind() == TypeKind.DECLARED) {
      boolean fromRawType = false;
      AnnotatedDeclaredType uncapturedType = (AnnotatedDeclaredType) type;
      for (AnnotatedTypeMirror typeArg : uncapturedType.getTypeArguments()) {
        if (AnnotatedTypes.isTypeArgOfRawType(typeArg)) {
          fromRawType = true;
          break;
        }
      }
      if (fromRawType) {
        DeclaredType capturedTypeMirror = (DeclaredType) typeMirror;
        for (int i = 0; i < capturedTypeMirror.getTypeArguments().size(); i++) {
          AnnotatedTypeMirror uncapturedTypeArg = uncapturedType.getTypeArguments().get(i);
          TypeMirror capturedTypeArgTM = capturedTypeMirror.getTypeArguments().get(i);
          if (uncapturedTypeArg.getKind() == TypeKind.WILDCARD
              && (TypesUtils.isCapturedTypeVariable(capturedTypeArgTM)
                  || capturedTypeArgTM.getKind() != TypeKind.WILDCARD)) {
            ((AnnotatedWildcardType) uncapturedTypeArg).setTypeArgOfRawType();
          }
        }
        return type;
      }
    }

    if (!shouldCapture(type, typeMirror)) {
      return type;
    }

    AnnotatedDeclaredType uncapturedType = (AnnotatedDeclaredType) type;
    DeclaredType capturedTypeMirror = (DeclaredType) typeMirror;
    // `capturedType` is the return value of this method.
    AnnotatedDeclaredType capturedType =
        (AnnotatedDeclaredType) AnnotatedTypeMirror.createType(capturedTypeMirror, this, false);

    nonWildcardTypeArgCopier.copy(uncapturedType, capturedType);

    AnnotatedDeclaredType typeDeclaration =
        (AnnotatedDeclaredType) getAnnotatedType(uncapturedType.getUnderlyingType().asElement());

    // A mapping from type variable to its type argument in the captured type.
    Map<TypeVariable, AnnotatedTypeMirror> typeVarToAnnotatedTypeArg = new HashMap<>();
    // A mapping from a captured type variable to the annotated captured type variable.
    Map<TypeVariable, AnnotatedTypeVariable> capturedTypeVarToAnnotatedTypeVar = new HashMap<>();
    // `newTypeArgs` will be the type arguments of the result of this method.
    List<AnnotatedTypeMirror> newTypeArgs = new ArrayList<>();
    for (int i = 0; i < typeDeclaration.getTypeArguments().size(); i++) {
      TypeVariable typeVarTypeMirror =
          (TypeVariable) typeDeclaration.getTypeArguments().get(i).getUnderlyingType();
      AnnotatedTypeMirror uncapturedTypeArg = uncapturedType.getTypeArguments().get(i);
      AnnotatedTypeMirror capturedTypeArg = capturedType.getTypeArguments().get(i);
      if (uncapturedTypeArg.getKind() == TypeKind.WILDCARD) {
        // The type argument is a captured type variable. Use the type argument from the
        // newly created and yet-to-be annotated capturedType. (The annotations are added
        // by #annotateCapturedTypeVar, which is called at the end of this method.)
        typeVarToAnnotatedTypeArg.put(typeVarTypeMirror, capturedTypeArg);
        newTypeArgs.add(capturedTypeArg);
        if (TypesUtils.isCapturedTypeVariable(capturedTypeArg.getUnderlyingType())) {
          // Also, add a mapping from the captured type variable to the annotated captured
          // type variable, so that if one captured type variable refers to another, the
          // same AnnotatedTypeVariable object is used.
          capturedTypeVarToAnnotatedTypeVar.put(
              ((AnnotatedTypeVariable) capturedTypeArg).getUnderlyingType(),
              (AnnotatedTypeVariable) capturedTypeArg);
        } else {
          // Javac used a declared type instead of a captured type variable.  This seems
          // to happen when the bounds of the captured type variable would have been
          // identical. This seems to be a violation of the JLS, but javac does this, so
          // the Checker Framework must handle that case. (See
          // https://bugs.openjdk.org/browse/JDK-8054309.)
          replaceAnnotations(
              ((AnnotatedWildcardType) uncapturedTypeArg).getSuperBound(), capturedTypeArg);
        }
      } else {
        // The type argument is not a wildcard.
        // typeVarTypeMirror is the type parameter for which uncapturedTypeArg is a type
        // argument.
        typeVarToAnnotatedTypeArg.put(typeVarTypeMirror, uncapturedTypeArg);
        if (uncapturedTypeArg.getKind() == TypeKind.TYPEVAR) {
          // If the type arg is a type variable also add it to the
          // typeVarToAnnotatedTypeArg map, so that references to the type variable are
          // substituted.
          AnnotatedTypeVariable typeVar = (AnnotatedTypeVariable) uncapturedTypeArg;
          typeVarToAnnotatedTypeArg.put(typeVar.getUnderlyingType(), typeVar);
        }
        newTypeArgs.add(uncapturedTypeArg);
      }
    }

    // Set the annotations of each captured type variable.
    List<AnnotatedTypeVariable> orderToCapture = order(capturedTypeVarToAnnotatedTypeVar.values());
    for (AnnotatedTypeVariable capturedTypeArg : orderToCapture) {
      int i = capturedTypeMirror.getTypeArguments().indexOf(capturedTypeArg.getUnderlyingType());
      AnnotatedTypeMirror uncapturedTypeArg = uncapturedType.getTypeArguments().get(i);
      AnnotatedTypeVariable typeVariable =
          (AnnotatedTypeVariable) typeDeclaration.getTypeArguments().get(i);
      annotateCapturedTypeVar(
          typeVarToAnnotatedTypeArg,
          capturedTypeVarToAnnotatedTypeVar,
          (AnnotatedWildcardType) uncapturedTypeArg,
          typeVariable,
          capturedTypeArg);
      newTypeArgs.set(i, capturedTypeArg);
    }

    capturedType.setTypeArguments(newTypeArgs);
    capturedType.addAnnotations(uncapturedType.getPrimaryAnnotations());
    return capturedType;
  }

  /**
   * Copies the non-wildcard type args from an uncapturedType to its capturedType. Also, ensures
   * that type variables in capturedType are the same object when they refer to the same type
   * variable.
   *
   * <p>To use, call {@link NonWildcardTypeArgCopier#copy} rather than a visit method.
   */
  private final NonWildcardTypeArgCopier nonWildcardTypeArgCopier = new NonWildcardTypeArgCopier();

  /**
   * Copies the non-wildcard type args from {@code uncapturedType} to {@code capturedType}. Also,
   * ensures that type variables in {@code capturedType} are the same object when they refer to the
   * same type variable.
   *
   * <p>To use, call {@link NonWildcardTypeArgCopier#copy} rather than a visit method.
   */
  private final class NonWildcardTypeArgCopier extends AnnotatedTypeCopier {

    /** Creates a new NonWildcardTypeArgCopier. */
    NonWildcardTypeArgCopier() {}

    /**
     * Copies the non-wildcard type args from {@code uncapturedType} to {@code capturedType}. Also,
     * ensures that type variables in {@code capturedType} are the same object when they refer to
     * the same type variable.
     *
     * @param uncapturedType a declared type that has not undergone capture conversion
     * @param capturedType the captured version of {@code uncapturedType} before it has been
     *     annotated
     */
    private void copy(AnnotatedDeclaredType uncapturedType, AnnotatedDeclaredType capturedType) {

      // The name "originalToCopy" means a mapping from the original to the copy, not an
      // original that needs to be copied.
      IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> originalToCopy =
          new IdentityHashMap<>();
      originalToCopy.put(uncapturedType, capturedType);
      int numTypeArgs = uncapturedType.getTypeArguments().size();

      AnnotatedTypeMirror[] newTypeArgs = new AnnotatedTypeMirror[numTypeArgs];
      // Mapping from type var to it's AnnotatedTypeVariable.  These are type variables
      // that are type arguments of the uncaptured type.
      Map<TypeVariable, AnnotatedTypeMirror> typeVarToAnnotatedTypeVar = new HashMap<>(numTypeArgs);
      // Copy the non-wildcard type args from uncapturedType to newTypeArgs.
      // If the non-wildcard type arg is a type var, add it to typeVarToAnnotatedTypeVar.
      for (int i = 0; i < numTypeArgs; i++) {
        AnnotatedTypeMirror uncapturedArg = uncapturedType.getTypeArguments().get(i);
        if (uncapturedArg.getKind() != TypeKind.WILDCARD) {
          AnnotatedTypeMirror copyOfArg = visit(uncapturedArg, originalToCopy);
          newTypeArgs[i] = copyOfArg;
          if (copyOfArg.getKind() == TypeKind.TYPEVAR) {
            typeVarToAnnotatedTypeVar.put(
                ((AnnotatedTypeVariable) copyOfArg).getUnderlyingType(), copyOfArg);
          }
        }
      }

      // Substitute the type variables in each type argument of capturedType using
      // typeVarToAnnotatedTypeVar.
      // This makes type variables in capturedType the same object when they are the same type
      // variable.
      for (int i = 0; i < numTypeArgs; i++) {
        AnnotatedTypeMirror uncapturedArg = uncapturedType.getTypeArguments().get(i);
        AnnotatedTypeMirror capturedArg = capturedType.getTypeArguments().get(i);
        // Note: This `if` statement can't be replaced with
        //   if (TypesUtils.isCapturedTypeVariable(capturedArg))
        // because if the bounds of the captured wildcard are equal, then instead of a
        // captured wildcard, the type of the bound is used.
        if (uncapturedArg.getKind() == TypeKind.WILDCARD) {
          AnnotatedTypeMirror newCapArg =
              typeVarSubstitutor.substituteWithoutCopyingTypeArguments(
                  typeVarToAnnotatedTypeVar, capturedArg);
          newTypeArgs[i] = newCapArg;
        }
      }
      // Set capturedType type args to newTypeArgs.
      capturedType.setTypeArguments(Arrays.asList(newTypeArgs));

      // Visit the enclosing type.
      if (uncapturedType.getEnclosingType() != null) {
        capturedType.setEnclosingType(
            (AnnotatedDeclaredType) visit(uncapturedType.getEnclosingType(), originalToCopy));
      }
    }
  }

  /**
   * Returns the list of type variables such that a type variable in the list only references type
   * variables at a lower index than itself.
   *
   * @param collection a collection of type variables
   * @return the type variables ordered so that each type variable only references earlier type
   *     variables
   */
  public List<AnnotatedTypeVariable> order(Collection<AnnotatedTypeVariable> collection) {
    List<AnnotatedTypeVariable> list = new ArrayList<>(collection);
    List<AnnotatedTypeVariable> ordered = new ArrayList<>();
    while (!list.isEmpty()) {
      AnnotatedTypeVariable free = doesNotContainOthers(list);
      list.remove(free);
      ordered.add(free);
    }
    return ordered;
  }

  /**
   * Returns the first TypeVariable in {@code collection} that does not lexically contain any other
   * type in the collection. If all the TypeVariables contain another, then it returns the first
   * TypeVariable in {@code collection}.
   *
   * @param collection a collection of type variables
   * @return the first TypeVariable in {@code collection} that does not contain any other type in
   *     the collection, except possibly itself
   */
  @SuppressWarnings("interning:not.interned") // must be the same object from collection
  private AnnotatedTypeVariable doesNotContainOthers(
      Collection<? extends AnnotatedTypeVariable> collection) {
    AnnotatedTypeVariable first = null;
    for (AnnotatedTypeVariable candidate : collection) {
      if (first == null) {
        first = candidate;
      }
      if (collection.stream()
          .noneMatch(other ->
              candidate != other && captureScanner.visit(candidate, other.getUnderlyingType()))) {
        return candidate;
      }
    }
    return first;
  }

  /**
   * Scanner that returns true if the underlying type of any part of an {@link AnnotatedTypeMirror}
   * is the passed captured type variable.
   *
   * <p>The second argument to visit must be a captured type variable.
   */
  @SuppressWarnings({
    "interning:not.interned",
    "TypeEquals"
  }) // Captured type vars can be compared with ==.
  private final SimpleAnnotatedTypeScanner<Boolean, TypeVariable> captureScanner =
      new SimpleAnnotatedTypeScanner<>(
          (type, other) -> type.getUnderlyingType() == other, Boolean::logicalOr, false);

  /**
   * Sets the annotated bounds for fresh type variable {@code capturedTypeVar}, so that it is the
   * capture of {@code wildcard}. Also, sets {@code capturedTypeVar}'s primary annotation if the
   * annotation on the bounds is identical.
   *
   * @param typeVarToAnnotatedTypeArg mapping from a (type mirror) type variable to its (annotated
   *     type mirror) type argument
   * @param capturedTypeVarToAnnotatedTypeVar mapping from a captured type variable to its {@link
   *     AnnotatedTypeMirror}
   * @param wildcard wildcard which is converted to {@code capturedTypeVar}
   * @param typeVariable type variable for which {@code wildcard} is a type argument
   * @param capturedTypeVar the fresh type variable which is side-effected by this method
   */
  private void annotateCapturedTypeVar(
      Map<TypeVariable, AnnotatedTypeMirror> typeVarToAnnotatedTypeArg,
      Map<TypeVariable, AnnotatedTypeVariable> capturedTypeVarToAnnotatedTypeVar,
      AnnotatedWildcardType wildcard,
      AnnotatedTypeVariable typeVariable,
      AnnotatedTypeVariable capturedTypeVar) {

    AnnotatedTypeMirror typeVarUpperBound =
        typeVarSubstitutor.substituteWithoutCopyingTypeArguments(
            typeVarToAnnotatedTypeArg, typeVariable.getUpperBound());
    AnnotatedTypeMirror upperBound =
        AnnotatedTypes.annotatedGLB(this, typeVarUpperBound, wildcard.getExtendsBound());
    if (upperBound.getKind() == TypeKind.INTERSECTION
        && capturedTypeVar.getUpperBound().getKind() != TypeKind.INTERSECTION) {
      // There is a bug in javac such that the upper bound of the captured type variable is
      // not the greatest lower bound. So the
      // captureTypeVar.getUnderlyingType().getUpperBound() may not
      // be the same type as upperbound.getUnderlyingType().  See
      // framework/tests/all-systems/Issue4890Interfaces.java,
      // framework/tests/all-systems/Issue4890.java and
      // framework/tests/all-systems/Issue4877.java.
      // (I think this is https://bugs.openjdk.org/browse/JDK-8039222.)
      for (AnnotatedTypeMirror bound : ((AnnotatedIntersectionType) upperBound).getBounds()) {
        if (types.isSameType(
            bound.underlyingType, capturedTypeVar.getUpperBound().getUnderlyingType())) {
          upperBound = bound;
        }
      }
    }

    capturedTypeVar.setUpperBound(upperBound);

    // typeVariable's lower bound is a NullType, so there's nothing to substitute.
    AnnotatedTypeMirror lowerBound =
        AnnotatedTypes.leastUpperBound(
            this, typeVariable.getLowerBound(), wildcard.getSuperBound());
    capturedTypeVar.setLowerBound(lowerBound);

    // Add as a primary annotation any qualifiers that are the same on the upper and lower
    // bound.
    AnnotationMirrorSet p =
        new AnnotationMirrorSet(capturedTypeVar.getUpperBound().getPrimaryAnnotations());
    p.retainAll(capturedTypeVar.getLowerBound().getPrimaryAnnotations());
    capturedTypeVar.replaceAnnotations(p);

    capturedTypeVarSubstitutor.substitute(capturedTypeVar, capturedTypeVarToAnnotatedTypeVar);
  }

  /**
   * Substitutes references to captured type variables.
   *
   * <p>Unlike {@link #typeVarSubstitutor}, this class does not copy the type. Call {@code
   * substitute} to use.
   */
  public final CapturedTypeVarSubstitutor capturedTypeVarSubstitutor =
      new CapturedTypeVarSubstitutor();

  /**
   * Substitutes references to captured types in {@code type} using {@code
   * capturedTypeVarToAnnotatedTypeVar}.
   *
   * <p>Unlike {@link #typeVarSubstitutor}, this class does not copy the type. Call {@code
   * substitute} to use.
   */
  public static class CapturedTypeVarSubstitutor extends AnnotatedTypeCopier {

    /** Creates a CapturedTypeVarSubstitutor. */
    public CapturedTypeVarSubstitutor() {}

    /** A mapping from a captured type variable to its AnnotatedTypeVariable. */
    private Map<TypeVariable, AnnotatedTypeVariable> capturedTypeVarToAnnotatedTypeVar;

    /**
     * Substitutes references to captured type variables in {@code type} using {@code
     * capturedTypeVarToAnnotatedTypeVar}.
     *
     * <p>Unlike {@link #typeVarSubstitutor}, this method does not copy the type.
     *
     * @param type the type whose captured type variables are substituted with those in {@code
     *     capturedTypeVarToAnnotatedTypeVar}
     * @param capturedTypeVarToAnnotatedTypeVar mapping from a TypeVariable (which is a captured
     *     type variable) to an AnnotatedTypeVariable
     */
    public void substitute(
        AnnotatedTypeVariable type,
        Map<TypeVariable, AnnotatedTypeVariable> capturedTypeVarToAnnotatedTypeVar) {
      this.capturedTypeVarToAnnotatedTypeVar = capturedTypeVarToAnnotatedTypeVar;
      IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> mapping = new IdentityHashMap<>();
      visit(type.getLowerBound(), mapping);
      visit(type.getUpperBound(), mapping);
      this.capturedTypeVarToAnnotatedTypeVar = null;
    }

    @Override
    public AnnotatedTypeMirror visitTypeVariable(
        AnnotatedTypeVariable original,
        IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> originalToCopy) {
      AnnotatedTypeMirror cap = capturedTypeVarToAnnotatedTypeVar.get(original.getUnderlyingType());
      if (cap != null) {
        return cap;
      }
      return super.visitTypeVariable(original, originalToCopy);
    }

    @Override
    protected <T extends AnnotatedTypeMirror> T makeOrReturnCopy(
        T original, IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> originalToCopy) {
      AnnotatedTypeMirror copy = originalToCopy.get(original);
      if (copy != null) {
        @SuppressWarnings("unchecked" // the key-value pairs in originalToCopy are always the same
        // kind of AnnotatedTypeMirror.
        )
        T copyCasted = (T) copy;
        return copyCasted;
      }

      if (original.getKind() == TypeKind.TYPEVAR) {
        AnnotatedTypeMirror captureType =
            capturedTypeVarToAnnotatedTypeVar.get(
                ((AnnotatedTypeVariable) original).getUnderlyingType());
        if (captureType != null) {
          originalToCopy.put(original, captureType);
          @SuppressWarnings("unchecked" // the key-value pairs in originalToCopy are always the same
          // kind of AnnotatedTypeMirror.
          )
          T captureTypeCasted = (T) captureType;
          return captureTypeCasted;
        }
      }
      originalToCopy.put(original, original);
      return original;
    }
  }

  /**
   * Returns true if the given wildcard is an extends wildcard.
   *
   * @param awt the wildcard type
   * @return true if awt is an extends wildcard
   */
  private boolean isExtendsWildcard(AnnotatedWildcardType awt) {
    return awt.getUnderlyingType().getSuperBound() == null;
  }

  /**
   * Returns the utility class for working with {@link Element}s.
   *
   * @return the utility class for working with {@link Element}s
   */
  public final Elements getElementUtils() {
    return this.elements;
  }

  /** Accessor for the tree utilities. */
  public Trees getTreeUtils() {
    return this.trees;
  }

  /**
   * Accessor for the processing environment.
   *
   * @return the processing environment
   */
  public ProcessingEnvironment getProcessingEnv() {
    return this.processingEnv;
  }

  /** Matches addition of a constant. */
  private static final Pattern plusConstant = Pattern.compile(" *\\+ *(-?[0-9]+)$");

  /** Matches subtraction of a constant. */
  private static final Pattern minusConstant = Pattern.compile(" *- *(-?[0-9]+)$");

  /** Matches a string whose only parens are at the beginning and end of the string. */
  private static final Pattern surroundingParensPattern = Pattern.compile("^\\([^()]\\)");

  /**
   * Given an expression, splits it into a subexpression and a constant offset. For example:
   *
   * <pre>{@code
   * "a" => <"a", "0">
   * "a + 5" => <"a", "5">
   * "a + -5" => <"a", "-5">
   * "a - 5" => <"a", "-5">
   * }</pre>
   *
   * There are methods that can only take as input an expression that represents a JavaExpression.
   * The purpose of this is to pre-process expressions to make those methods more likely to succeed.
   *
   * @param expression an expression to remove a constant offset from
   * @return a sub-expression and a constant offset. The offset is "0" if this routine is unable to
   *     split the given expression
   */
  // TODO: generalize.  There is no reason this couldn't handle arbitrary addition and subtraction
  // expressions, given the Index Checker's support for OffsetEquation.  That might even make its
  // implementation simpler.
  public static ExpressionAndOffset getExpressionAndOffset(String expression) {
    String expr = expression;
    String offset = "0";

    // Is this normalization necessary?
    // Remove surrounding whitespace.
    expr = expr.trim();
    // Remove surrounding parentheses.
    if (surroundingParensPattern.matcher(expr).matches()) {
      expr = expr.substring(1, expr.length() - 2).trim();
    }

    Matcher mPlus = plusConstant.matcher(expr);
    Matcher mMinus = minusConstant.matcher(expr);
    if (mPlus.find()) {
      expr = expr.substring(0, mPlus.start());
      offset = mPlus.group(1);
    } else if (mMinus.find()) {
      expr = expr.substring(0, mMinus.start());
      offset = negateConstant(mMinus.group(1));
    }

    if (offset.equals("-0")) {
      offset = "0";
    }

    expr = expr.intern();
    offset = offset.intern();

    return new ExpressionAndOffset(expr, offset);
  }

  /**
   * An expression and a constant offset that is added to it.
   *
   * @param expression an expression
   * @param offset a constant offset, as a string; "0" means no offset
   */
  public record ExpressionAndOffset(String expression, String offset) {}

  /**
   * Given an expression string, returns its negation.
   *
   * @param constantExpression a string representing an integer constant
   * @return the negation of constantExpression
   */
  // Also see Subsequence.negateString which is similar but more sophisticated.
  public static String negateConstant(String constantExpression) {
    if (constantExpression.startsWith("-")) {
      return constantExpression.substring(1);
    } else {
      if (constantExpression.startsWith("+")) {
        constantExpression = constantExpression.substring(1);
      }
      return "-" + constantExpression;
    }
  }

  /**
   * Returns {@code null} or an annotated type mirror that type argument inference should assume
   * {@code expressionTree} is assigned to.
   *
   * <p>If {@code null} is returned, inference proceeds normally.
   *
   * <p>If a type is returned, then inference assumes that {@code expressionTree} was assigned to
   * it. This biases the inference algorithm toward the annotations in the returned type. In
   * particular, if the annotations on type variables in invariant positions are a supertype of the
   * annotations inferred, the supertype annotations are chosen.
   *
   * <p>This implementation returns null, but subclasses can override this method to return a type.
   *
   * @param expressionTree an expression which has no assignment context and for which type
   *     arguments need to be inferred
   * @return {@code null} or an annotated type mirror that inference should pretend {@code
   *     expressionTree} is assigned to
   */
  public @Nullable AnnotatedTypeMirror getDummyAssignedTo(ExpressionTree expressionTree) {
    return null;
  }

  /**
   * Returns true if the annotation {@code am} has the name of {@code annoClass}. Values are
   * ignored.
   *
   * <p>In the end, all annotation comparisons are by name. This method is faster than {@link
   * AnnotationUtils#areSameByClass(AnnotationMirror, Class)} because it caches the name of {@code
   * annoClass} rather than computing it on each invocation of this method.
   *
   * @param am the AnnotationMirror whose class to compare
   * @param annoClass the class to compare
   * @return true if annoClass is the class of am
   */
  public boolean areSameByClass(AnnotationMirror am, Class<? extends Annotation> annoClass) {
    if (!shouldCache) {
      return AnnotationUtils.areSameByName(am, annoClass.getCanonicalName());
    }
    @SuppressWarnings("nullness") // assume getCanonicalName returns non-null
    String canonicalName = annotationClassNames.computeIfAbsent(annoClass, Class::getCanonicalName);
    return AnnotationUtils.areSameByName(am, canonicalName);
  }

  /**
   * Returns true if the collection contains the annotation. Using {@code Collection.contains} does
   * not always work, because it does not use {@link AnnotationUtils#areSame} for comparison.
   *
   * <p>In the end, all annotation comparisons are by name. This method is faster than {@link
   * AnnotationUtils#containsSameByClass(Collection, Class)} because it (actually, its callee)
   * caches the name of {@code annoClass} rather than computing it each time.
   *
   * @param c a collection of AnnotationMirrors
   * @param annoClass the annotation class to search for in c
   * @return true iff c contains an annotation of class annoClass, according to {@link
   *     #areSameByClass}
   */
  public boolean containsSameByClass(
      Collection<? extends AnnotationMirror> c, Class<? extends Annotation> annoClass) {
    return getAnnotationByClass(c, annoClass) != null;
  }

  /**
   * Returns the AnnotationMirror in {@code c} that has class {@code annoClass}.
   *
   * <p>This method is faster than {@link AnnotationUtils#getAnnotationByClass(Collection, Class)}
   * because it (actually, its callee) caches the name of the class rather than computing it each
   * time.
   *
   * @param c a collection of AnnotationMirrors
   * @param annoClass the class to search for in c
   * @return an AnnotationMirror with class {@code annoClass} iff c contains one, according to
   *     areSameByClass; otherwise, {@code null}
   */
  public @Nullable AnnotationMirror getAnnotationByClass(
      Collection<? extends AnnotationMirror> c, Class<? extends Annotation> annoClass) {
    for (AnnotationMirror an : c) {
      if (areSameByClass(an, annoClass)) {
        return an;
      }
    }
    return null;
  }

  /**
   * Changes the type of {@code rhsATM} when being assigned to a field, for use by whole-program
   * inference. The default implementation does nothing.
   *
   * @param lhsTree the tree for the field whose type will be changed
   * @param element the element for the field whose type will be changed
   * @param fieldName the name of the field whose type will be changed
   * @param rhsATM the type of the expression being assigned to the field, which is side-effected by
   *     this method
   */
  public void wpiAdjustForUpdateField(
      Tree lhsTree, Element element, String fieldName, AnnotatedTypeMirror rhsATM) {}

  /**
   * Changes the type of {@code rhsATM} when being assigned to anything other than a field, for use
   * by whole-program inference. The default implementation does nothing.
   *
   * @param rhsATM the type of the rhs of the pseudo-assignment, which is side-effected by this
   *     method
   */
  public void wpiAdjustForUpdateNonField(AnnotatedTypeMirror rhsATM) {}

  /**
   * Returns true if whole-program inference should infer types for receiver expressions. For some
   * type systems, such as nullness, it doesn't make sense for WPI to do inference on receivers.
   *
   * @return true if WPI should infer types for method receiver parameters, false otherwise
   */
  public boolean wpiShouldInferTypesForReceivers() {
    return true;
  }

  /**
   * Returns true if whole-program inference should infer a type from an assignment whose right-hand
   * side has the null type, such as the {@code null} literal. For most type systems, the null type
   * is annotated with the bottom qualifier and therefore an assignment of {@code null} says nothing
   * about the type of the left-hand side. For the Nullness type system, by contrast, such an
   * assignment is exactly what makes the left-hand side {@code @Nullable}.
   *
   * @return true if WPI should infer types from assignments whose right-hand side has the null
   *     type, false otherwise
   */
  public boolean wpiShouldInferFromNullAssignments() {
    return false;
  }

  /**
   * Side-effects the method or constructor annotations to make any desired changes before writing
   * to an annotation file.
   *
   * @param className the class that contains the method, for diagnostics only
   * @param methodAnnos the method or constructor annotations to modify
   * @see #wpiPrepareMethodForWriting(
   *     WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos,
   *     Collection<WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos>,
   *     Collection<WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos>)
   */
  public void wpiPrepareMethodForWriting(String className, AMethod methodAnnos) {
    // This implementation does nothing.
  }

  /**
   * Side-effects the method or constructor annotations to make any desired changes before writing
   * to an ajava file.
   *
   * <p>Overriding implementations should call {@code super.wpiPrepareMethodForWriting()}.
   *
   * @param methodAnnos the method or constructor annotations to modify
   * @param inSupertypes the method or constructor annotations for all overridden methods; not
   *     side-effected
   * @param inSubtypes the method or constructor annotations for all overriding methods; not
   *     side-effected
   */
  public void wpiPrepareMethodForWriting(
      WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos methodAnnos,
      Collection<WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos> inSupertypes,
      Collection<WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos> inSubtypes) {
    Map<String, InferredDeclared> precondMap = methodAnnos.getPreconditions();
    Map<String, InferredDeclared> postcondMap = methodAnnos.getPostconditions();
    String className = methodAnnos.className;
    String methodName = methodAnnos.declaration.getName().toString();
    for (WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos inSupertype :
        inSupertypes) {
      // methodName and otherMethodName are usually the same, but not for constructors.
      String otherMethodName = inSupertype.declaration.getName().toString();
      makeConditionConsistentWithOtherMethod(
          methodName,
          otherMethodName,
          className,
          inSupertype.className,
          precondMap,
          inSupertype,
          true,
          true);
      makeConditionConsistentWithOtherMethod(
          methodName,
          otherMethodName,
          className,
          inSupertype.className,
          postcondMap,
          inSupertype,
          false,
          true);
    }
    for (WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos inSubtype : inSubtypes) {
      // methodName and otherMethodName are usually the same, but not for constructors.
      String otherMethodName = inSubtype.declaration.getName().toString();
      makeConditionConsistentWithOtherMethod(
          methodName,
          otherMethodName,
          className,
          inSubtype.className,
          precondMap,
          inSubtype,
          true,
          false);
      makeConditionConsistentWithOtherMethod(
          methodName,
          otherMethodName,
          className,
          inSubtype.className,
          postcondMap,
          inSubtype,
          false,
          false);
    }
  }

  /**
   * Performs side effects to make {@code conditionMap} obey behavioral subtyping constraints with
   * {@code otherDeclAnnos}, that is, postconditions must be at least as strong as the postcondition
   * on the superclass, and preconditions must be at most as strong as the condition on the
   * superclass.
   *
   * <p>Overriding implementations should call {@code
   * super.makeConditionConsistentWithOtherMethod()}.
   *
   * @param methodName the method name, for diagnostics only
   * @param otherMethodName the other method name, for diagnostics only
   * @param className the class containing the method
   * @param otherClassName the class containing the other method, for diagnostics only
   * @param conditionMap pre- or post-condition annotations on a method M; might be side-effected
   * @param otherDeclAnnos annotations on a method that M overrides or that overrides M; that is, on
   *     a method in the same "method family" as M; might be side-effected
   * @param isPrecondition true if the annotations are pre-condition annotations, false if they are
   *     post-condition annotations
   * @param otherIsSupertype true if {@code otherDeclAnnos} are on a supertype; false if they are on
   *     a subtype
   */
  protected void makeConditionConsistentWithOtherMethod(
      String methodName,
      String otherMethodName,
      String className,
      String otherClassName,
      Map<String, InferredDeclared> conditionMap,
      WholeProgramInferenceJavaParserStorage.CallableDeclarationAnnos otherDeclAnnos,
      boolean isPrecondition,
      boolean otherIsSupertype) {
    for (Map.Entry<String, InferredDeclared> entry : conditionMap.entrySet()) {
      String expr = entry.getKey();
      InferredDeclared pair = entry.getValue();
      AnnotatedTypeMirror inferredType = pair.inferred();
      AnnotatedTypeMirror declaredType = pair.declared();
      if (otherIsSupertype ? isPrecondition : !isPrecondition) {
        // other is a supertype & compare preconditions, or
        // other is a subtype & compare postconditions.
        Map<String, InferredDeclared> otherConditionMap =
            isPrecondition ? otherDeclAnnos.getPreconditions() : otherDeclAnnos.getPostconditions();
        // TODO: Complete support for "every expression" conditions, then remove the
        // `!otherConditionMap.containsKey(expr)` test.
        // If a condition map contains the key "every expression", that means that inference
        // completed without inferring any conditions of that type.  For example, if no
        // @EnsuresCalledMethods was inferred for any expression, the map would contain the
        // key "every expression", which is not a legal Java expression.
        if (otherConditionMap.containsKey("every expression")
            || !otherConditionMap.containsKey(expr)) {
          // `otherInferredType` was inferred to be the top type.
          // Put the top type on `inferredType`.
          inferredType.replaceAnnotations(declaredType.getPrimaryAnnotations());
        } else {
          AnnotatedTypeMirror otherInferredType =
              otherDeclAnnos.getPreOrPostconditionsForExpression(
                  isPrecondition ? Analysis.BeforeOrAfter.BEFORE : Analysis.BeforeOrAfter.AFTER,
                  className,
                  methodName,
                  expr,
                  declaredType,
                  this);
          this.getWholeProgramInference().updateAtmWithLub(inferredType, otherInferredType);
        }
      }
    }
  }

  /**
   * Returns true if {@code annotatedForAnno}, which is an {@link
   * org.checkerframework.framework.qual.AnnotatedFor} annotation, applies to this checker.
   *
   * @param annotatedForAnno an {@link AnnotatedFor} annotation
   * @return true if {@code annotatedForAnno} applies to this checker
   */
  public boolean doesAnnotatedForApplyToThisChecker(AnnotationMirror annotatedForAnno) {
    List<String> annotatedForCheckers =
        AnnotationUtils.getElementValueArray(
            annotatedForAnno, annotatedForValueElement, String.class);
    for (String annoForChecker : annotatedForCheckers) {
      if (checker.getUpstreamCheckerNames().contains(annoForChecker)
          || CheckerMain.matchesFullyQualifiedProcessor(
              annoForChecker, checker.getUpstreamCheckerNames(), true)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the {@code expression} field/element of the given contract annotation.
   *
   * @param contractAnno a {@link RequiresQualifier}, {@link EnsuresQualifier}, or {@link
   *     EnsuresQualifierIf}
   * @return the {@code expression} field/element of the given annotation
   */
  public List<String> getContractExpressions(AnnotationMirror contractAnno) {
    DeclaredType annoType = contractAnno.getAnnotationType();
    if (types.isSameType(annoType, requiresQualifierTM)) {
      return AnnotationUtils.getElementValueArray(
          contractAnno, requiresQualifierExpressionElement, String.class);
    } else if (types.isSameType(annoType, ensuresQualifierTM)) {
      return AnnotationUtils.getElementValueArray(
          contractAnno, ensuresQualifierExpressionElement, String.class);
    } else if (types.isSameType(annoType, ensuresQualifierIfTM)) {
      return AnnotationUtils.getElementValueArray(
          contractAnno, ensuresQualifierIfExpressionElement, String.class);
    } else {
      throw new BugInCF("Not a contract annotation: " + contractAnno);
    }
  }

  /**
   * Returns the {@code value} field/element of the given contract list annotation.
   *
   * @param contractListAnno a {@link org.checkerframework.framework.qual.RequiresQualifier.List
   *     RequiresQualifier.List}, {@link org.checkerframework.framework.qual.EnsuresQualifier.List
   *     EnsuresQualifier.List}, or {@link
   *     org.checkerframework.framework.qual.EnsuresQualifierIf.List EnsuresQualifierIf.List}
   * @return the {@code value} field/element of the given annotation
   */
  public List<AnnotationMirror> getContractListValues(AnnotationMirror contractListAnno) {
    DeclaredType annoType = contractListAnno.getAnnotationType();
    if (types.isSameType(annoType, requiresQualifierListTM)) {
      return AnnotationUtils.getElementValueArray(
          contractListAnno, requiresQualifierListValueElement, AnnotationMirror.class);
    } else if (types.isSameType(annoType, ensuresQualifierListTM)) {
      return AnnotationUtils.getElementValueArray(
          contractListAnno, ensuresQualifierListValueElement, AnnotationMirror.class);
    } else if (types.isSameType(annoType, ensuresQualifierIfListTM)) {
      return AnnotationUtils.getElementValueArray(
          contractListAnno, ensuresQualifierIfListValueElement, AnnotationMirror.class);
    } else {
      throw new BugInCF("Not a contract list annotation: " + contractListAnno);
    }
  }

  /**
   * Returns true if the type is immutable. Subclasses can override this method to add types that
   * are mutable, but the annotated type of an object is immutable.
   *
   * @param type type to test
   * @return true if the type is immutable
   */
  public boolean isImmutable(TypeMirror type) {
    if (type.getKind().isPrimitive()) {
      return true;
    }
    return ImmutableTypes.isImmutable(TypeAnnotationUtils.unannotatedType(type).toString());
  }

  @Override
  public boolean isSideEffectFree(ExecutableElement methodElement) {
    if (assumeSideEffectFree || (assumePureGetters && ElementUtils.isGetter(methodElement))) {
      return true;
    }
    if (ElementUtils.isRecordAccessor(methodElement)
        && ElementUtils.isAutoGeneratedRecordMember(methodElement)) {
      return true;
    }
    for (AnnotationMirror anno : getDeclAnnotations(methodElement)) {
      if (areSameByClass(anno, org.checkerframework.dataflow.qual.SideEffectFree.class)
          || areSameByClass(anno, org.checkerframework.dataflow.qual.Pure.class)
          || areSameByClass(anno, org.jmlspecs.annotation.Pure.class)) {
        return true;
      }
    }
    return false;
  }

  @Override
  public boolean isDeterministic(ExecutableElement methodElement) {
    if (assumeDeterministic || (assumePureGetters && ElementUtils.isGetter(methodElement))) {
      return true;
    }
    if (ElementUtils.isRecordAccessor(methodElement)
        && ElementUtils.isAutoGeneratedRecordMember(methodElement)) {
      return true;
    }
    for (AnnotationMirror anno : getDeclAnnotations(methodElement)) {
      if (areSameByClass(anno, org.checkerframework.dataflow.qual.Deterministic.class)
          || areSameByClass(anno, org.checkerframework.dataflow.qual.Pure.class)
          || areSameByClass(anno, org.jmlspecs.annotation.Pure.class)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given method might have side effects but does not unrefine its receiver.
   *
   * @param methodElement a method
   * @return true if the method does not unrefine its receiver
   */
  public boolean hasDoesNotUnrefineReceiver(ExecutableElement methodElement) {
    for (AnnotationMirror am : getDeclAnnotations(methodElement)) {
      if (areSameByClass(am, org.checkerframework.framework.qual.DoesNotUnrefineReceiver.class)) {
        List<String> typeSystems =
            AnnotationUtils.getElementValueArray(
                am, doesNotUnrefineReceiverValueElement, String.class);
        if (typeSystems.contains("allcheckers")) {
          return true;
        }
        for (String prefix : checker.getSuppressWarningsPrefixes()) {
          if (typeSystems.contains(prefix)) {
            return true;
          }
        }
        return false;
      }
    }
    return false;
  }

  /**
   * Outputs a message about {@link #getAnnotatedType}, if logging is on.
   *
   * <p>Set the value of {@link #debugGat} to {@literal true} to enable logging.
   *
   * <p>Any {@link Tree} arguments will be formatted using {@link TreeUtils#toStringTruncated(Tree,
   * int)} at a maximum length of 60.
   *
   * @param format a format string
   * @param args arguments to the format string
   */
  @FormatMethod
  public void logGat(String format, @Nullable Object... args) {
    if (debugGat) {
      SystemP.sleep(1); // logging can interleave with typechecker output

      // Shorten tree arguments to keep the output readable.
      for (int i = 0; i < args.length; ++i) {
        Object arg = args[i];
        if (arg instanceof Tree argTree) {
          args[i] = TreeUtils.toStringTruncated(argTree, 60);
        }
      }

      System.out.printf(format, args);
    }
  }
}
