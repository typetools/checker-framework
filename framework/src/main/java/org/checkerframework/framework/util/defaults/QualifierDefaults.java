package org.checkerframework.framework.util.defaults;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Name;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.AnnotatedFor;
import org.checkerframework.framework.qual.DefaultQualifier;
import org.checkerframework.framework.qual.TypeUseLocation;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedNoType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedUnionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.visitor.AnnotatedTypeScanner;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.MapsP;
import org.plumelib.util.StringsP;

/**
 * Determines the default qualifiers on a type. Default qualifiers are specified via the {@link
 * org.checkerframework.framework.qual.DefaultQualifier} annotation.
 *
 * @see org.checkerframework.framework.qual.DefaultQualifier
 */
public class QualifierDefaults {

  // TODO add visitor state to get the default annotations from the top down?
  // TODO apply from package elements also
  // TODO try to remove some dependencies (e.g. on factory)

  /**
   * True if a default should be applied to type vars located in the type being defaulted. This
   * should only ever be true when the type variable is a local variable, non-component use, i.e.,
   *
   * <pre>{@code
   * <T> void method(@NOT_HERE T tIn) {
   *     T t = tIn;
   * }
   * }</pre>
   *
   * The local variable T will be defaulted in order to allow dataflow to refine T. This variable
   * will be false if dataflow is not in use.
   */
  private boolean applyToTypeVar = false;

  /** Element utilities to use. */
  private final Elements elements;

  /** The value() element/field of a @DefaultQualifier annotation. */
  protected final ExecutableElement defaultQualifierValueElement;

  /** The locations() element/field of a @DefaultQualifier annotation. */
  protected final ExecutableElement defaultQualifierLocationsElement;

  /** The value() element/field of a @DefaultQualifier.List annotation. */
  protected final ExecutableElement defaultQualifierListValueElement;

  /** AnnotatedTypeFactory to use. */
  private final AnnotatedTypeFactory atypeFactory;

  /** Defaults for checked code. */
  private final DefaultSet checkedCodeDefaults = new DefaultSet();

  /** Defaults for unchecked code. */
  private final DefaultSet uncheckedCodeDefaults = new DefaultSet();

  /** Size for caches. */
  private static final int CACHE_SIZE = 300;

  /** Mapping from an Element to the bound type. */
  protected final Map<Element, BoundType> elementToBoundType = MapsP.createLruCache(CACHE_SIZE);

  /**
   * Defaults that a type system has explicitly declared for an Element, via {@link
   * #addElementDefault}. See {@link #addElementDefault} for how they interact with the other
   * defaults.
   */
  private final IdentityHashMap<Element, DefaultSet> elementDeclaredDefaults =
      new IdentityHashMap<>();

  /**
   * Memoizes {@link #defaultsAt}: a mapping from an Element to all the defaults that apply to that
   * Element, including the defaults contributed by the Element's enclosing scopes.
   *
   * <p>This is an LRU cache, because most Elements map to {@link ScopeDefaults#EMPTY} and an
   * unbounded map would retain an entry for every scope in the compilation.
   */
  private final Map<Element, ScopeDefaults> defaultsAtCache = MapsP.createLruCache(CACHE_SIZE);

  /**
   * Memoizes {@link #precedenceList} for the scopes that have defaults of their own. A scope
   * without such defaults needs no entry, because its precedence list is one of the two shared
   * precedence lists {@link #checkedCodePrecedenceList} and {@link
   * #uncheckedThenCheckedPrecedenceList}. Like {@link #defaultsAtCache}, this is an LRU cache.
   */
  private final Map<Element, PrecedenceList> precedenceListCache = MapsP.createLruCache(CACHE_SIZE);

  /**
   * The precedence list for a scope that has no element defaults and to which conservative defaults
   * do not apply. Computed on demand by {@link #getCheckedCodePrecedenceList}.
   */
  private @Nullable PrecedenceList checkedCodePrecedenceList = null;

  /**
   * The precedence list for a scope that has no element defaults and to which conservative defaults
   * apply. Computed on demand by {@link #getUncheckedThenCheckedPrecedenceList}.
   */
  private @Nullable PrecedenceList uncheckedThenCheckedPrecedenceList = null;

  /** A mapping of Element &rarr; true if that element is AnnotatedFor this type system. */
  private final IdentityHashMap<Element, Boolean> elementAnnotatedFors = new IdentityHashMap<>();

  /** CLIMB locations whose standard default is top for a given type system. */
  public static final List<TypeUseLocation> STANDARD_CLIMB_DEFAULTS_TOP =
      List.of(
          TypeUseLocation.LOCAL_VARIABLE,
          TypeUseLocation.RESOURCE_VARIABLE,
          TypeUseLocation.EXCEPTION_PARAMETER,
          TypeUseLocation.IMPLICIT_UPPER_BOUND);

  /** CLIMB locations whose standard default is bottom for a given type system. */
  public static final List<TypeUseLocation> STANDARD_CLIMB_DEFAULTS_BOTTOM =
      List.of(TypeUseLocation.IMPLICIT_LOWER_BOUND);

  /**
   * Locations whose default, when applied at the top level of a type, annotates some node other
   * than the node being visited: the alternatives of a union type, or the parameter, receiver, or
   * return types of an executable type.
   */
  private static final Set<TypeUseLocation> CROSS_NODE_LOCATIONS =
      Collections.unmodifiableSet(
          EnumSet.of(
              TypeUseLocation.EXCEPTION_PARAMETER,
              TypeUseLocation.RECEIVER,
              TypeUseLocation.PARAMETER,
              TypeUseLocation.RETURN,
              TypeUseLocation.CONSTRUCTOR_RESULT));

  /** Locations whose default can annotate a node below the top level of a type. */
  private static final Set<TypeUseLocation> DESCENDANT_LOCATIONS =
      Collections.unmodifiableSet(
          EnumSet.of(
              TypeUseLocation.LOWER_BOUND,
              TypeUseLocation.EXPLICIT_LOWER_BOUND,
              TypeUseLocation.IMPLICIT_LOWER_BOUND,
              TypeUseLocation.UPPER_BOUND,
              TypeUseLocation.EXPLICIT_UPPER_BOUND,
              TypeUseLocation.IMPLICIT_UPPER_BOUND,
              TypeUseLocation.OTHERWISE,
              TypeUseLocation.ALL));

  /**
   * Locations whose default annotates a node only while the bounds of a type variable or wildcard
   * are being traversed, and therefore never annotates the top-level node.
   */
  private static final Set<TypeUseLocation> BOUND_LOCATIONS =
      Collections.unmodifiableSet(
          EnumSet.of(
              TypeUseLocation.LOWER_BOUND,
              TypeUseLocation.EXPLICIT_LOWER_BOUND,
              TypeUseLocation.IMPLICIT_LOWER_BOUND,
              TypeUseLocation.UPPER_BOUND,
              TypeUseLocation.EXPLICIT_UPPER_BOUND,
              TypeUseLocation.IMPLICIT_UPPER_BOUND));

  /** List of TypeUseLocations that are valid for unchecked code defaults. */
  private static final List<TypeUseLocation> validUncheckedCodeDefaultLocations =
      List.of(
          TypeUseLocation.FIELD,
          TypeUseLocation.PARAMETER,
          TypeUseLocation.RETURN,
          TypeUseLocation.RECEIVER,
          TypeUseLocation.UPPER_BOUND,
          TypeUseLocation.LOWER_BOUND,
          TypeUseLocation.OTHERWISE,
          TypeUseLocation.ALL);

  /** Standard unchecked default locations that should be top. */
  // Fields are defaulted to top so that warnings are issued at field reads, which we believe are
  // more common than field writes. Future work is to specify different defaults for field reads
  // and field writes.  (When a field is written to, its type should be bottom.)
  public static final List<TypeUseLocation> STANDARD_UNCHECKED_DEFAULTS_TOP =
      List.of(TypeUseLocation.RETURN, TypeUseLocation.FIELD, TypeUseLocation.UPPER_BOUND);

  /** Standard unchecked default locations that should be bottom. */
  public static final List<TypeUseLocation> STANDARD_UNCHECKED_DEFAULTS_BOTTOM =
      List.of(TypeUseLocation.PARAMETER, TypeUseLocation.LOWER_BOUND);

  /** True if conservative defaults should be used in unannotated source code. */
  private final boolean useConservativeDefaultsSource;

  /** True if conservative defaults should be used for bytecode. */
  private final boolean useConservativeDefaultsBytecode;

  /**
   * Returns an array of locations that are valid for the unchecked value defaults. These are
   * determined simply by syntax: since an entire file is type-checked, it is not possible for local
   * variables to be unchecked.
   *
   * @return the locations that are valid for the unchecked value defaults
   */
  public static List<TypeUseLocation> validLocationsForUncheckedCodeDefaults() {
    return validUncheckedCodeDefaultLocations;
  }

  /**
   * Creates a new QualifierDefaults.
   *
   * @param elements interface to Element data in the current processing environment
   * @param atypeFactory an annotated type factory, used to get annotations by name
   */
  public QualifierDefaults(Elements elements, AnnotatedTypeFactory atypeFactory) {
    this.elements = elements;
    this.atypeFactory = atypeFactory;
    this.useConservativeDefaultsBytecode =
        atypeFactory.getChecker().useConservativeDefault("bytecode");
    this.useConservativeDefaultsSource = atypeFactory.getChecker().useConservativeDefault("source");
    ProcessingEnvironment processingEnv = atypeFactory.getProcessingEnv();
    this.defaultQualifierValueElement =
        TreeUtils.getMethod(DefaultQualifier.class, "value", 0, processingEnv);
    this.defaultQualifierLocationsElement =
        TreeUtils.getMethod(DefaultQualifier.class, "locations", 0, processingEnv);
    this.defaultQualifierListValueElement =
        TreeUtils.getMethod(DefaultQualifier.List.class, "value", 0, processingEnv);
  }

  @Override
  public String toString() {
    // displays the checked and unchecked code defaults
    return StringsP.joinLines(
        "Checked code defaults: ",
        StringsP.joinLines(checkedCodeDefaults),
        "Unchecked code defaults: ",
        StringsP.joinLines(uncheckedCodeDefaults),
        "useConservativeDefaultsSource: " + useConservativeDefaultsSource,
        "useConservativeDefaultsBytecode: " + useConservativeDefaultsBytecode);
  }

  /**
   * Returns true if a default with TypeUseLocation OTHERWISE or ALL is specified.
   *
   * @return true if we found a Default with location OTHERWISE or ALL
   */
  public boolean hasDefaultsForCheckedCode() {
    for (Default def : checkedCodeDefaults) {
      if (def.location == TypeUseLocation.OTHERWISE || def.location == TypeUseLocation.ALL) {
        return true;
      }
    }
    return false;
  }

  /** Adds standard unchecked defaults that do not conflict with previously added defaults. */
  public void addUncheckedStandardDefaults() {
    QualifierHierarchy qualHierarchy = this.atypeFactory.getQualifierHierarchy();
    AnnotationMirrorSet tops = qualHierarchy.getTopAnnotations();
    AnnotationMirrorSet bottoms = qualHierarchy.getBottomAnnotations();

    for (TypeUseLocation loc : STANDARD_UNCHECKED_DEFAULTS_TOP) {
      // Only add standard defaults in locations where a default has not be specified
      for (AnnotationMirror top : tops) {
        if (!conflictsWithExistingDefaults(uncheckedCodeDefaults, top, loc)) {
          addUncheckedCodeDefault(top, loc);
        }
      }
    }

    for (TypeUseLocation loc : STANDARD_UNCHECKED_DEFAULTS_BOTTOM) {
      for (AnnotationMirror bottom : bottoms) {
        // Only add standard defaults in locations where a default has not be specified
        if (!conflictsWithExistingDefaults(uncheckedCodeDefaults, bottom, loc)) {
          addUncheckedCodeDefault(bottom, loc);
        }
      }
    }
  }

  /** Adds standard CLIMB defaults that do not conflict with previously added defaults. */
  public void addClimbStandardDefaults() {
    QualifierHierarchy qualHierarchy = this.atypeFactory.getQualifierHierarchy();
    AnnotationMirrorSet tops = qualHierarchy.getTopAnnotations();
    AnnotationMirrorSet bottoms = qualHierarchy.getBottomAnnotations();

    for (TypeUseLocation loc : STANDARD_CLIMB_DEFAULTS_TOP) {
      for (AnnotationMirror top : tops) {
        if (!conflictsWithExistingDefaults(checkedCodeDefaults, top, loc)) {
          // Only add standard defaults in locations where a default has not been
          // specified
          addCheckedCodeDefault(top, loc);
        }
      }
    }

    for (TypeUseLocation loc : STANDARD_CLIMB_DEFAULTS_BOTTOM) {
      for (AnnotationMirror bottom : bottoms) {
        if (!conflictsWithExistingDefaults(checkedCodeDefaults, bottom, loc)) {
          // Only add standard defaults in locations where a default has not been
          // specified
          addCheckedCodeDefault(bottom, loc);
        }
      }
    }
  }

  /**
   * Adds a default annotation. A programmer can override this by writing the @DefaultQualifier
   * annotation on an element.
   *
   * @param absoluteDefaultAnno the default annotation mirror
   * @param location the type use location
   */
  public void addCheckedCodeDefault(
      AnnotationMirror absoluteDefaultAnno, TypeUseLocation location) {
    clearDefaultsCaches();
    checkDuplicates(checkedCodeDefaults, absoluteDefaultAnno, location);
    checkedCodeDefaults.add(new Default(absoluteDefaultAnno, location));
  }

  /**
   * Adds a default annotation for unchecked elements.
   *
   * @param uncheckedDefaultAnno the default annotation mirror
   * @param location the type use location
   */
  public void addUncheckedCodeDefault(
      AnnotationMirror uncheckedDefaultAnno, TypeUseLocation location) {
    clearDefaultsCaches();
    checkDuplicates(uncheckedCodeDefaults, uncheckedDefaultAnno, location);
    checkIsValidUncheckedCodeLocation(uncheckedDefaultAnno, location);

    uncheckedCodeDefaults.add(new Default(uncheckedDefaultAnno, location));
  }

  /** Sets the default annotation for unchecked elements, with specific locations. */
  public void addUncheckedCodeDefaults(
      AnnotationMirror absoluteDefaultAnno, TypeUseLocation[] locations) {
    for (TypeUseLocation location : locations) {
      addUncheckedCodeDefault(absoluteDefaultAnno, location);
    }
  }

  public void addCheckedCodeDefaults(
      AnnotationMirror absoluteDefaultAnno, TypeUseLocation[] locations) {
    for (TypeUseLocation location : locations) {
      addCheckedCodeDefault(absoluteDefaultAnno, location);
    }
  }

  /**
   * Sets the default annotation for the given element and location.
   *
   * <p>The default behaves like a {@code @DefaultQualifier} annotation written on {@code elem},
   * except that it takes precedence over a {@code @DefaultQualifier} annotation that is written on
   * {@code elem} itself. Thus, the default applies within {@code elem} and within the elements that
   * {@code elem} encloses; it takes precedence over the defaults on the elements that enclose
   * {@code elem}; and the defaults on the elements that {@code elem} encloses take precedence over
   * it. As with {@code @DefaultQualifier}, an alias is replaced by its canonical qualifier.
   *
   * <p>As for a {@code @DefaultQualifier} annotation, a default for {@link
   * TypeUseLocation#OTHERWISE} applies only where no registered or {@code @DefaultQualifier}
   * default for a more concrete location applies, even one on an element that encloses {@code
   * elem}; see {@link #applicationOrder}.
   *
   * <p>Call this method before the type of {@code elem}, or of any element that {@code elem}
   * encloses, is computed. A type that was computed earlier does not reflect the default.
   *
   * @param elem the scope to set the default within
   * @param elementDefaultAnno the default to set
   * @param location the location to apply the default to
   * @throws BugInCF if this type system does not support the qualifier
   */
  public void addElementDefault(
      Element elem, AnnotationMirror elementDefaultAnno, TypeUseLocation location) {
    AnnotationMirror anno = atypeFactory.canonicalAnnotation(elementDefaultAnno);
    if (!atypeFactory.isSupportedQualifier(anno)) {
      throw new BugInCF(
          "addElementDefault: unsupported qualifier " + elementDefaultAnno + " for " + elem);
    }
    DefaultSet prevset = elementDeclaredDefaults.get(elem);
    if (prevset != null) {
      checkDuplicates(prevset, anno, location);
    } else {
      prevset = new DefaultSet();
      elementDeclaredDefaults.put(elem, prevset);
    }
    if (prevset.add(new Default(anno, location))) {
      clearDefaultsCaches();
    }
  }

  /**
   * Discards every memoized answer that a newly-added default could invalidate. The standard
   * defaults methods {@code addClimbStandardDefaults}, {@code addUncheckedStandardDefaults}, and
   * the plural {@code add*CodeDefaults} all funnel through {@link #addCheckedCodeDefault} or {@link
   * #addUncheckedCodeDefault}, so those two methods plus {@link #addElementDefault} are the only
   * callers this method needs.
   */
  private void clearDefaultsCaches() {
    defaultsAtCache.clear();
    precedenceListCache.clear();
    checkedCodePrecedenceList = null;
    uncheckedThenCheckedPrecedenceList = null;
  }

  /**
   * Discards the memoized results of {@link #defaultsAt}, and of {@link #precedenceList}, which
   * depends on them. Call this when the {@code DefaultQualifier} annotations that {@link
   * AnnotatedTypeFactory#getDeclAnnotation} returns may have changed, such as when the type factory
   * starts processing a new compilation unit whose ajava file supplies different annotations.
   */
  public void clearDefaultsAtCache() {
    defaultsAtCache.clear();
    precedenceListCache.clear();
  }

  /**
   * Throws an exception if the given location is not a valid location for an unchecked code
   * default.
   *
   * @param uncheckedDefaultAnno the unchecked code default annotation; used only for the error
   *     message
   * @param location the location to check
   */
  private void checkIsValidUncheckedCodeLocation(
      AnnotationMirror uncheckedDefaultAnno, TypeUseLocation location) {
    if (!validLocationsForUncheckedCodeDefaults().contains(location)) {
      throw new BugInCF(
          "Invalid unchecked code default location: " + location + " -> " + uncheckedDefaultAnno);
    }
  }

  private void checkDuplicates(
      DefaultSet previousDefaults, AnnotationMirror newAnno, TypeUseLocation newLoc) {
    if (conflictsWithExistingDefaults(previousDefaults, newAnno, newLoc)) {
      throw new BugInCF(
          "Only one qualifier from a hierarchy can be the default. Existing: "
              + previousDefaults
              + " and new: "
              + new Default(newAnno, newLoc));
    }
  }

  /**
   * Returns true if there are conflicts with existing defaults.
   *
   * @param previousDefaults the previous defaults
   * @param newAnno the new annotation
   * @param newLoc the location of the type use
   * @return true if there are conflicts with existing defaults
   */
  private boolean conflictsWithExistingDefaults(
      DefaultSet previousDefaults, AnnotationMirror newAnno, TypeUseLocation newLoc) {
    QualifierHierarchy qualHierarchy = atypeFactory.getQualifierHierarchy();

    for (Default previous : previousDefaults) {
      if (!AnnotationUtils.areSame(newAnno, previous.anno) && previous.location == newLoc) {
        AnnotationMirror previousTop = qualHierarchy.getTopAnnotation(previous.anno);
        if (qualHierarchy.isSubtypeQualifiersOnly(newAnno, previousTop)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Applies default annotations to a type obtained from an {@link
   * javax.lang.model.element.Element}.
   *
   * @param elt the element from which the type was obtained
   * @param type the type to annotate
   */
  public void annotate(Element elt, AnnotatedTypeMirror type) {
    if (elt != null) {
      switch (elt.getKind()) {
        case FIELD,
            LOCAL_VARIABLE,
            PARAMETER,
            RESOURCE_VARIABLE,
            EXCEPTION_PARAMETER,
            ENUM_CONSTANT -> {
          String varName = elt.getSimpleName().toString();
          ((GenericAnnotatedTypeFactory<?, ?, ?, ?>) atypeFactory)
              .getDefaultForTypeAnnotator()
              .defaultTypeFromName(type, varName);
        }
        case METHOD -> {
          String methodName = elt.getSimpleName().toString();
          AnnotatedTypeMirror returnType = ((AnnotatedExecutableType) type).getReturnType();
          ((GenericAnnotatedTypeFactory<?, ?, ?, ?>) atypeFactory)
              .getDefaultForTypeAnnotator()
              .defaultTypeFromName(returnType, methodName);
        }
        default -> {} // do nothing
      }
    }

    applyDefaultsElement(elt, type);
  }

  /**
   * Applies default annotations to a type given a {@link com.sun.source.tree.Tree}.
   *
   * @param tree the tree from which the type was obtained
   * @param type the type to annotate
   */
  public void annotate(Tree tree, AnnotatedTypeMirror type) {
    applyDefaults(tree, type);
  }

  /**
   * Determines the nearest enclosing element for a tree by climbing the tree toward the root and
   * obtaining the element for the first declaration (variable, method, or class) that encloses the
   * tree. Initializers of local variables are handled in a special way: within an initializer we
   * look for the DefaultQualifier(s) annotation and keep track of the previously visited tree.
   * TODO: explain the behavior better.
   *
   * @param tree the tree
   * @return the nearest enclosing element for a tree
   */
  private @Nullable Element nearestEnclosingExceptLocal(Tree tree) {
    TreePath path = atypeFactory.getPath(tree);
    if (path == null) {
      Element element = atypeFactory.getEnclosingElementForArtificialTree(tree);
      if (element != null) {
        return element;
      } else {
        return TreeUtils.elementFromTree(tree);
      }
    }

    Tree prev = null;

    for (Tree t : path) {
      switch (t.getKind()) {
        case ANNOTATED_TYPE, ANNOTATION -> {
          // If the tree is in an annotation, then there is no relevant scope.
          return null;
        }
        case VARIABLE -> {
          VariableTree vtree = (VariableTree) t;
          ExpressionTree vtreeInit = vtree.getInitializer();
          @SuppressWarnings("interning:not.interned") // check cached value
          boolean sameAsPrev = (vtreeInit != null && prev == vtreeInit);
          if (sameAsPrev) {
            Element elt = TreeUtils.elementFromDeclaration((VariableTree) t);
            AnnotationMirror d = atypeFactory.getDeclAnnotation(elt, DefaultQualifier.class);
            AnnotationMirror ds = atypeFactory.getDeclAnnotation(elt, DefaultQualifier.List.class);

            if (d == null && ds == null) {
              break;
            }
          }
          if (prev != null && prev instanceof ModifiersTree) {
            // Annotations are modifiers. We do not want to apply the local variable
            // default to annotations. Without this, test fenum/TestSwitch failed,
            // because the default for an argument became incompatible with the declared
            // type.
            break;
          }
          return TreeUtils.elementFromDeclaration((VariableTree) t);
        }
        case METHOD -> {
          return TreeUtils.elementFromDeclaration((MethodTree) t);
        }
        case CLASS, RECORD, ENUM, INTERFACE, ANNOTATION_TYPE -> {
          return TreeUtils.elementFromDeclaration((ClassTree) t);
        }
        default -> {} // Do nothing.
      }
      prev = t;
    }

    return null;
  }

  /**
   * Applies default annotations to a type. A {@link com.sun.source.tree.Tree} determines the
   * appropriate scope for defaults.
   *
   * <p>For instance, if the tree is associated with a declaration (e.g., it's the use of a field,
   * or a method invocation), defaults in the scope of the <i>declaration</i> are used; if the tree
   * is not associated with a declaration (e.g., a typecast), defaults in the scope of the tree are
   * used.
   *
   * @param tree the tree associated with the type
   * @param type the type to which defaults will be applied
   * @see #applyDefaultsElement(javax.lang.model.element.Element,
   *     org.checkerframework.framework.type.AnnotatedTypeMirror)
   */
  private void applyDefaults(Tree tree, AnnotatedTypeMirror type) {

    // The location to take defaults from.
    Element elt;
    switch (tree.getKind()) {
      case MEMBER_SELECT -> elt = TreeUtils.elementFromUse((MemberSelectTree) tree);
      case IDENTIFIER -> {
        elt = TreeUtils.elementFromUse((IdentifierTree) tree);
        if (ElementUtils.isTypeDeclaration(elt)) {
          // If the identifier is a type, then use the scope of the tree.
          elt = nearestEnclosingExceptLocal(tree);
        }
      }
      case METHOD_INVOCATION -> elt = TreeUtils.elementFromUse((MethodInvocationTree) tree);
      // TODO cases for array access, etc. -- every expression tree
      // (The above probably means that we should use defaults in the
      // scope of the declaration of the array.  Is that right?  -MDE)
      default ->
          // If no associated symbol was found, use the tree's (lexical) scope.
          elt = nearestEnclosingExceptLocal(tree);
        // elt = nearestEnclosing(tree);
    }
    // System.out.println("applyDefaults on tree " + tree +
    //        " gives elt: " + elt + "(" + elt.getKind() + ")");

    boolean defaultTypeVarLocals =
        (atypeFactory
                instanceof GenericAnnotatedTypeFactory<?, ?, ?, ?> genericAnnotatedTypeFactory)
            && genericAnnotatedTypeFactory.getShouldDefaultTypeVarLocals();
    // A binding variable nested in a record pattern is not defaulted, so its type is the type
    // variable itself.
    applyToTypeVar =
        defaultTypeVarLocals
            && elt != null
            && ElementUtils.isLocalVariable(elt)
            && !atypeFactory.isNestedBindingVariable(elt)
            && type.getKind() == TypeKind.TYPEVAR;
    applyDefaultsElement(elt, type);
    applyToTypeVar = false;
  }

  /** The default {@code value} element for a @DefaultQualifier annotation. */
  private static final TypeUseLocation[] defaultQualifierValueDefault =
      new TypeUseLocation[] {org.checkerframework.framework.qual.TypeUseLocation.ALL};

  /**
   * Creates a DefaultSet from a @DefaultQualifier annotation.
   *
   * @param dq a @DefaultQualifier annotation
   * @return a DefaultSet corresponding to the @DefaultQualifier annotation
   */
  private @Nullable DefaultSet fromDefaultQualifier(AnnotationMirror dq) {
    @SuppressWarnings("unchecked")
    Name cls = AnnotationUtils.getElementValueClassName(dq, defaultQualifierValueElement);
    AnnotationMirror anno = AnnotationBuilder.fromName(elements, cls);

    if (anno == null) {
      return null;
    }

    anno = atypeFactory.canonicalAnnotation(anno);

    if (atypeFactory.isSupportedQualifier(anno)) {
      TypeUseLocation[] locations =
          AnnotationUtils.getElementValueEnumArray(
              dq,
              defaultQualifierLocationsElement,
              TypeUseLocation.class,
              defaultQualifierValueDefault);
      DefaultSet ret = new DefaultSet();
      for (TypeUseLocation loc : locations) {
        ret.add(new Default(anno, loc));
      }
      return ret;
    } else {
      return null;
    }
  }

  private boolean isElementAnnotatedForThisChecker(Element elt) {
    boolean elementAnnotatedForThisChecker = false;

    if (elt == null) {
      throw new BugInCF("Call of QualifierDefaults.isElementAnnotatedForThisChecker with null");
    }

    if (elementAnnotatedFors.containsKey(elt)) {
      return elementAnnotatedFors.get(elt);
    }

    AnnotationMirror annotatedFor = atypeFactory.getDeclAnnotation(elt, AnnotatedFor.class);

    if (annotatedFor != null) {
      elementAnnotatedForThisChecker =
          atypeFactory.doesAnnotatedForApplyToThisChecker(annotatedFor);
    }

    if (!elementAnnotatedForThisChecker) {
      Element parent;
      if (elt.getKind() == ElementKind.PACKAGE) {
        // elt.getEnclosingElement() on a package is null; therefore,
        // use the dedicated method.
        parent = ElementUtils.parentPackage((PackageElement) elt, elements);
      } else {
        parent = elt.getEnclosingElement();
      }

      if (parent != null && isElementAnnotatedForThisChecker(parent)) {
        elementAnnotatedForThisChecker = true;
      }
    }

    if (atypeFactory.shouldCache && !atypeFactory.isParsingAnnotationFiles()) {
      elementAnnotatedFors.put(elt, elementAnnotatedForThisChecker);
    }

    return elementAnnotatedForThisChecker;
  }

  /**
   * Returns the defaults that apply to the given Element, considering defaults from enclosing
   * Elements.
   *
   * @param elt an element, or null
   * @return the defaults
   */
  private ScopeDefaults defaultsAt(@Nullable Element elt) {
    if (elt == null) {
      return ScopeDefaults.EMPTY;
    }

    ScopeDefaults cached = defaultsAtCache.get(elt);
    if (cached != null) {
      return cached;
    }

    // Non-empty if non-null, because addElementDefault stores a set only when adding to it.
    DefaultSet elementDefaults = elementDeclaredDefaults.get(elt);
    DefaultSet qualifierDefaults = new DefaultSet();

    AnnotationMirror dqAnno = atypeFactory.getDeclAnnotation(elt, DefaultQualifier.class);
    if (dqAnno != null) {
      Set<Default> p = fromDefaultQualifier(dqAnno);
      if (p != null) {
        qualifierDefaults.addAll(p);
      }
    }

    AnnotationMirror dqListAnno = atypeFactory.getDeclAnnotation(elt, DefaultQualifier.List.class);
    if (dqListAnno != null) {
      List<AnnotationMirror> values =
          AnnotationUtils.getElementValueArray(
              dqListAnno, defaultQualifierListValueElement, AnnotationMirror.class);
      for (AnnotationMirror listDqAnno : values) {
        Set<Default> p = fromDefaultQualifier(listDqAnno);
        if (p != null) {
          qualifierDefaults.addAll(p);
        }
      }
    }

    Element parent;
    if (elt.getKind() == ElementKind.PACKAGE) {
      parent = ElementUtils.parentPackage((PackageElement) elt, elements);
    } else {
      parent = elt.getEnclosingElement();
    }

    ScopeDefaults parentDefaults = defaultsAt(parent);
    ScopeDefaults result;
    if (elementDefaults == null && qualifierDefaults.isEmpty()) {
      result = parentDefaults;
    } else {
      // The scope's own defaults come first, so that they take precedence over the defaults of
      // the enclosing scopes.  Within the scope, the registered defaults come first, so that they
      // take precedence over the scope's @DefaultQualifier annotations.  The new list is a copy,
      // so a later call to addElementDefault does not change the result.
      List<Default> nearestFirst = new ArrayList<>();
      if (elementDefaults != null) {
        nearestFirst.addAll(elementDefaults);
      }
      addAllAbsent(nearestFirst, qualifierDefaults);
      addAllAbsent(nearestFirst, parentDefaults.nearestFirst());
      result = new ScopeDefaults(nearestFirst, applicationOrder(nearestFirst));
    }

    // Memoize the empty answer as well as a non-empty one: most elements have no applicable
    // default, and recomputing that walks the whole chain of enclosing scopes every time.
    // Do not memoize while an annotation file is being parsed, because the @DefaultQualifier
    // annotations that it supplies might not have been recorded yet, so the result might be
    // incomplete.
    if (atypeFactory.shouldCache && !atypeFactory.isParsingAnnotationFiles()) {
      defaultsAtCache.put(elt, result);
    }

    return result;
  }

  /**
   * Appends to {@code nearestFirst} each of the given defaults that it does not already contain.
   * Omitting such a default does not change which defaults apply, because the earlier, equal
   * default has already been applied wherever the omitted one would be; but it avoids a redundant
   * pass over the type in {@link #applyDefaultsElement}.
   *
   * <p>This uses {@link List#contains} rather than a hash set, because {@link Default#hashCode}
   * hashes an {@link AnnotationMirror}, whose {@code hashCode} is not consistent with {@link
   * Default#equals}. The lists are short.
   *
   * @param nearestFirst a list of defaults, which this method side-effects
   * @param defaults the defaults to append to {@code nearestFirst}
   */
  private static void addAllAbsent(List<Default> nearestFirst, Iterable<Default> defaults) {
    for (Default def : defaults) {
      if (!nearestFirst.contains(def)) {
        nearestFirst.add(def);
      }
    }
  }

  /**
   * Returns the given defaults in the order in which to apply them. A default that is applied
   * earlier takes precedence over one that is applied later.
   *
   * <p>The defaults for locations other than {@link TypeUseLocation#OTHERWISE} keep the order of
   * {@code nearestFirst}, whatever their locations. For example, a {@code @DefaultQualifier} for
   * {@link TypeUseLocation#ALL} on a method precedes a {@code @DefaultQualifier} for {@link
   * TypeUseLocation#RETURN} on the enclosing class.
   *
   * <p>{@link TypeUseLocation#OTHERWISE} means "apply if nothing more concrete is provided", so a
   * default for {@link TypeUseLocation#OTHERWISE} is moved later, past the defaults for concrete
   * locations (that is, locations other than {@link TypeUseLocation#OTHERWISE} and {@link
   * TypeUseLocation#ALL}) from any scope, but not past a default for {@link TypeUseLocation#ALL} in
   * the same type hierarchy, since {@link TypeUseLocation#ALL} is not more concrete. For example, a
   * {@code @DefaultQualifier} for {@link TypeUseLocation#OTHERWISE} on a method follows a
   * {@code @DefaultQualifier} for {@link TypeUseLocation#RETURN} on the enclosing class, but it
   * precedes a {@code @DefaultQualifier} for {@link TypeUseLocation#ALL} on the enclosing class.
   *
   * <p>Thus, an {@link TypeUseLocation#OTHERWISE} default precedes a default for a concrete
   * location from an enclosing scope that is farther out than a {@link TypeUseLocation#ALL} default
   * in the same hierarchy. That concrete default does not apply anyway: it is overridden by the
   * {@link TypeUseLocation#ALL} default, which belongs to a nearer scope. For example, suppose that
   * a method has a {@code @DefaultQualifier} for {@link TypeUseLocation#OTHERWISE}, its enclosing
   * class has one for {@link TypeUseLocation#ALL}, and the class's enclosing class has one for
   * {@link TypeUseLocation#RETURN}, all in one hierarchy. Within the class, the {@link
   * TypeUseLocation#ALL} default takes precedence over the {@link TypeUseLocation#RETURN} default;
   * within the method, the {@link TypeUseLocation#OTHERWISE} default takes precedence over the
   * {@link TypeUseLocation#ALL} default. So the method's return type gets the {@link
   * TypeUseLocation#OTHERWISE} default.
   *
   * @param nearestFirst defaults, in the order described by {@link ScopeDefaults#nearestFirst()}
   * @return the defaults in the order in which to apply them
   */
  private List<Default> applicationOrder(List<Default> nearestFirst) {
    QualifierHierarchy qualHierarchy = atypeFactory.getQualifierHierarchy();
    List<Default> result = new ArrayList<>(nearestFirst.size());
    // The OTHERWISE defaults that are not yet in the result.
    List<Default> otherwiseDefaults = new ArrayList<>();
    for (Default def : nearestFirst) {
      switch (def.location) {
        case OTHERWISE -> otherwiseDefaults.add(def);
        case ALL -> {
          // A default that follows this one in its hierarchy never applies, so an OTHERWISE
          // default in the same hierarchy must precede it.  A registered default whose qualifier
          // the type system does not support belongs to no hierarchy.
          if (atypeFactory.isSupportedQualifier(def.anno)) {
            AnnotationMirror top = qualHierarchy.getTopAnnotation(def.anno);
            for (Iterator<Default> iter = otherwiseDefaults.iterator(); iter.hasNext(); ) {
              Default otherwise = iter.next();
              if (atypeFactory.isSupportedQualifier(otherwise.anno)
                  && AnnotationUtils.areSame(top, qualHierarchy.getTopAnnotation(otherwise.anno))) {
                result.add(otherwise);
                iter.remove();
              }
            }
          }
          result.add(def);
        }
        default -> result.add(def);
      }
    }
    result.addAll(otherwiseDefaults);
    return result;
  }

  /**
   * Given an element, returns true if the conservative default should be applied for it. Handles
   * elements from bytecode or source code.
   *
   * @param annotationScope the element that the conservative default might apply to
   * @return true if the conservative default applies to the given element
   */
  public boolean applyConservativeDefaults(@Nullable Element annotationScope) {
    if (annotationScope == null) {
      return false;
    }

    if (!useConservativeDefaultsBytecode && !useConservativeDefaultsSource) {
      // Every path below returns false when both flags are false, and the checks below are
      // expensive.
      return false;
    }

    if (uncheckedCodeDefaults.isEmpty()) {
      return false;
    }

    // TODO: I would expect this:
    //   atypeFactory.isFromByteCode(annotationScope)) {
    // to work instead of the
    // isElementFromByteCode/declarationFromElement/isFromStubFile calls,
    // but it doesn't work correctly and tests fail.

    boolean isFromStubFile = atypeFactory.isFromStubFile(annotationScope);
    boolean isBytecode =
        ElementUtils.isElementFromByteCode(annotationScope)
            && atypeFactory.declarationFromElement(annotationScope) == null
            && !isFromStubFile;
    if (isBytecode) {
      return useConservativeDefaultsBytecode && !isElementAnnotatedForThisChecker(annotationScope);
    } else if (isFromStubFile) {
      // TODO: Types in stub files not annotated for a particular checker should be
      // treated as unchecked bytecode.  For now, all types in stub files are treated as
      // checked code. Eventually, @AnnotateFor(checker) will be programmatically added
      // to methods in stub files supplied via the @Stubfile annotation.  Stub files will
      // be treated like unchecked code except for methods in the scope for an @AnnotatedFor.
      return false;
    } else if (useConservativeDefaultsSource) {
      return !isElementAnnotatedForThisChecker(annotationScope);
    }
    return false;
  }

  /**
   * Applies default annotations to a type, in the order given by {@link #precedenceList}.
   *
   * <p>For a discussion on the rules for application of source code and conservative defaults,
   * please see the linked manual sections.
   *
   * @param annotationScope the element representing the nearest enclosing default annotation scope
   *     for the type
   * @param type the type to which defaults will be applied
   * @checker_framework.manual #effective-qualifier The effective qualifier on a type (defaults and
   *     inference)
   * @checker_framework.manual #annotating-libraries Annotating libraries
   */
  private void applyDefaultsElement(@Nullable Element annotationScope, AnnotatedTypeMirror type) {
    PrecedenceList defaults = precedenceList(annotationScope);
    DefaultApplierElement applier =
        createDefaultApplierElement(atypeFactory, annotationScope, type, applyToTypeVar);
    applier.applyDefaults(defaults);
  }

  /**
   * Returns every default that applies to the given scope, in the order in which the defaults are
   * to be applied: first the defaults that {@link #addElementDefault} registered for the scope or
   * for one of its enclosing scopes, together with the {@code @DefaultQualifier} annotations on the
   * scope and on its enclosing scopes; then the conservative defaults if conservative defaults
   * apply to the scope; and last the checked code defaults. A default that is applied earlier takes
   * precedence over one that is applied later.
   *
   * <p>{@link #applicationOrder} gives the order within the first group.
   *
   * <p>The result is memoized, and callers must not modify the result.
   *
   * @param annotationScope the element representing the nearest enclosing default annotation scope
   *     for the type, or null
   * @return the defaults that apply to {@code annotationScope}, in the order to apply them
   */
  protected PrecedenceList precedenceList(@Nullable Element annotationScope) {
    if (annotationScope == null) {
      return getCheckedCodePrecedenceList();
    }

    PrecedenceList cached = precedenceListCache.get(annotationScope);
    if (cached != null) {
      return cached;
    }

    ScopeDefaults scopeDefaults = defaultsAt(annotationScope);
    boolean conservative = applyConservativeDefaults(annotationScope);

    if (scopeDefaults.isEmpty()) {
      // The common case.  Return a shared precedence list, so that the overwhelming majority of
      // scopes need no per-scope storage at all.
      return conservative
          ? getUncheckedThenCheckedPrecedenceList()
          : getCheckedCodePrecedenceList();
    }

    List<Default> list = new ArrayList<>(scopeDefaults.inApplicationOrder());
    if (conservative) {
      list.addAll(uncheckedCodeDefaults);
    }
    list.addAll(checkedCodeDefaults);
    PrecedenceList result = makePrecedenceList(list);

    if (atypeFactory.shouldCache && !atypeFactory.isParsingAnnotationFiles()) {
      precedenceListCache.put(annotationScope, result);
    }
    return result;
  }

  /**
   * Returns the precedence list for a scope that has no element defaults and to which conservative
   * defaults do not apply.
   *
   * @return the precedence list consisting of just the checked code defaults
   */
  private PrecedenceList getCheckedCodePrecedenceList() {
    if (checkedCodePrecedenceList == null) {
      checkedCodePrecedenceList = makePrecedenceList(new ArrayList<>(checkedCodeDefaults));
    }
    return checkedCodePrecedenceList;
  }

  /**
   * Returns the precedence list for a scope that has no element defaults and to which conservative
   * defaults apply.
   *
   * @return the precedence list consisting of the unchecked code defaults then the checked code
   *     defaults
   */
  private PrecedenceList getUncheckedThenCheckedPrecedenceList() {
    if (uncheckedThenCheckedPrecedenceList == null) {
      List<Default> list = new ArrayList<>(uncheckedCodeDefaults);
      list.addAll(checkedCodeDefaults);
      uncheckedThenCheckedPrecedenceList = makePrecedenceList(list);
    }
    return uncheckedThenCheckedPrecedenceList;
  }

  /**
   * Creates a {@link PrecedenceList} for the defaults that apply to a scope.
   *
   * @param defaults every default that applies to the scope, in the order in which to apply them
   * @return a precedence list for {@code defaults}
   */
  private PrecedenceList makePrecedenceList(List<Default> defaults) {
    // Pass minimizeDefaults a copy, so that an override that modifies its argument cannot shorten
    // the complete list.
    return new PrecedenceList(defaults, minimizeDefaults(new ArrayList<>(defaults)));
  }

  /**
   * The defaults that apply to a scope, other than the checked code defaults and the conservative
   * defaults: those that {@link QualifierDefaults#addElementDefault} registered and those written
   * as {@code @DefaultQualifier}.
   *
   * <p>Each component is a list rather than a {@link DefaultSet}, because a {@link DefaultSet} is
   * sorted by location and then by annotation name, but precedence is decided by the scope that a
   * default comes from and by whether the default is registered. Callers must not modify either
   * list.
   *
   * @param nearestFirst all the defaults, nearest scope first; within one scope, the registered
   *     defaults precede the {@code @DefaultQualifier} defaults. This is needed to compute the
   *     defaults of a nested scope.
   * @param inApplicationOrder all the defaults, in the order in which to apply them; see {@link
   *     QualifierDefaults#applicationOrder}
   */
  private record ScopeDefaults(List<Default> nearestFirst, List<Default> inApplicationOrder) {

    /** No defaults at all. */
    public static final ScopeDefaults EMPTY =
        new ScopeDefaults(Collections.emptyList(), Collections.emptyList());

    /**
     * Returns true if there are no defaults.
     *
     * @return true if there are no defaults
     */
    public boolean isEmpty() {
      return nearestFirst.isEmpty();
    }
  }

  /**
   * A precedence list: every {@link Default} that applies to some scope, in the order in which to
   * apply them, together with whether applying them all in one traversal of the type gives the same
   * result as traversing the type once per {@link Default}.
   *
   * <p>The two orders differ only when a {@link Default} that annotates a node below the top level
   * of the type precedes a {@link Default} that annotates, from the top-level node, some node other
   * than the top-level node. Within a single {@link DefaultSet} that cannot happen, because a
   * {@link DefaultSet} is sorted by {@link TypeUseLocation} and the cross-node locations all
   * precede the descendant locations. It can happen where two {@link DefaultSet}s are concatenated,
   * because the second one starts over at a low {@link TypeUseLocation}.
   *
   * <p>They also differ when the type is a local type variable whose primary annotation is
   * defaulted, if the type variable is recursive (such as {@code T extends Comparable<T>}), and a
   * {@link Default} for a bound location precedes any other {@link Default}. The bounds contain the
   * very same type variable node, so a traversal for the bound {@link Default} annotates that node
   * first. One traversal for all {@link Default}s instead may apply the later {@link Default} to
   * that node first: either at the top level, before it reaches the bounds, or at an occurrence
   * within one bound (such as the first type argument of {@code T extends Pair<T, ? super T>}),
   * before it reaches the occurrence within another bound.
   */
  protected static class PrecedenceList {

    /**
     * The defaults, in the order in which to apply them, without the ones that {@link
     * QualifierDefaults#minimizeDefaults} removed. Callers must not modify this array.
     */
    public final Default[] defaults;

    /**
     * Every default that applies to the scope, in the order in which to apply them. This differs
     * from {@link #defaults} only if {@link QualifierDefaults#minimizeDefaults} removed something.
     * It is used for an applier that customizes how a default is applied, for which the assumptions
     * that justify removing a default do not hold. Callers must not modify this array.
     */
    public final Default[] allDefaults;

    /** True if one traversal of the type suffices for all of {@link #defaults}. */
    public final boolean singlePassSafe;

    /**
     * True if one traversal of the type suffices for all of {@link #defaults} even when the type is
     * a local type variable whose primary annotation is defaulted. This implies {@link
     * #singlePassSafe}.
     */
    public final boolean singlePassSafeForTypeVar;

    /**
     * Creates a PrecedenceList.
     *
     * @param allDefaults every default that applies to the scope, in the order in which to apply
     *     them
     * @param defaults {@code allDefaults} without the entries that {@link
     *     QualifierDefaults#minimizeDefaults} removed; its elements must appear in {@code
     *     allDefaults}, in the same order
     */
    public PrecedenceList(List<Default> allDefaults, List<Default> defaults) {
      this.defaults = defaults.toArray(new Default[0]);
      // minimizeDefaults only removes entries, so equal sizes mean equal contents.
      this.allDefaults =
          allDefaults.size() == defaults.size()
              ? this.defaults
              : allDefaults.toArray(new Default[0]);
      boolean safe = true;
      boolean safeForTypeVar = true;
      boolean sawDescendantLocation = false;
      boolean sawBoundLocation = false;
      for (Default def : this.defaults) {
        if (sawDescendantLocation && CROSS_NODE_LOCATIONS.contains(def.location)) {
          safe = false;
          safeForTypeVar = false;
          break;
        }
        if (sawBoundLocation) {
          safeForTypeVar = false;
        }
        if (DESCENDANT_LOCATIONS.contains(def.location)) {
          sawDescendantLocation = true;
        }
        if (BOUND_LOCATIONS.contains(def.location)) {
          sawBoundLocation = true;
        }
      }
      this.singlePassSafe = safe;
      this.singlePassSafeForTypeVar = safeForTypeVar;
    }
  }

  /**
   * Removes from a precedence list every {@link Default} that a preceding {@link Default} makes
   * redundant, namely one whose location and qualifier hierarchy both already appeared.
   *
   * <p>Dropping such a {@link Default} does not change the result. Two {@link Default}s with the
   * same location reach {@link DefaultApplierElement#addAnnotation} at exactly the same nodes,
   * because which nodes a scan annotates depends on the location, the scope, and the structure of
   * the type, but never on the qualifier. {@code addAnnotation} fills a hierarchy only when that
   * hierarchy is empty, and the two {@link Default}s are in the same hierarchy, so the later one is
   * a no-op. Keeping the earlier one preserves which qualifier wins.
   *
   * <p>A {@link Default} whose qualifier is not a qualifier of this type system is never redundant,
   * because applying it does nothing at all.
   *
   * <p>This method removes nothing if the type system's canonicalization depends on the type being
   * annotated, because then which hierarchy a {@link Default} lands in is not known here. An
   * applier that overrides {@link DefaultApplierElement#addAnnotation} does not use this method's
   * result; see {@link DefaultApplierElement#applyDefaults}.
   *
   * @param defaults a precedence list
   * @return the precedence list, without the redundant entries
   */
  protected List<Default> minimizeDefaults(List<Default> defaults) {
    if (canonicalAnnotationIsTypeDependent()) {
      // Two defaults that are in the same hierarchy here might be in different hierarchies at
      // some node of the type, where each of them would be applied, so neither is redundant.
      return defaults;
    }
    QualifierHierarchy qualHierarchy = atypeFactory.getQualifierHierarchy();
    EnumMap<TypeUseLocation, AnnotationMirrorSet> seen = new EnumMap<>(TypeUseLocation.class);
    List<Default> result = new ArrayList<>(defaults.size());
    for (Default def : defaults) {
      AnnotationMirror anno = atypeFactory.canonicalAnnotation(def.anno);
      if (!atypeFactory.isSupportedQualifier(anno)) {
        // The qualifier is in no hierarchy of this type system, so it has no top and applying
        // it is a no-op.  Retain it rather than crashing in getTopAnnotation.
        result.add(def);
        continue;
      }
      AnnotationMirror top = qualHierarchy.getTopAnnotation(anno);
      AnnotationMirrorSet tops =
          seen.computeIfAbsent(def.location, __ -> new AnnotationMirrorSet());
      if (tops.add(top)) {
        result.add(def);
      }
    }
    return result;
  }

  /**
   * For each class of applier that has been used, whether it overrides {@link
   * DefaultApplierElement#applyDefault} or {@link DefaultApplierElement#addAnnotation}.
   */
  private static final Map<Class<?>, Boolean> applierIsCustomizedCache = new ConcurrentHashMap<>();

  /**
   * Returns true if the given class overrides {@link DefaultApplierElement#applyDefault}, {@link
   * DefaultApplierElement#addAnnotation}, or {@link DefaultApplierElement#shouldBeAnnotated}, any
   * of which may apply a default other than in the way that {@link #minimizeDefaults} and the
   * single-traversal optimization assume. For example, an override of {@code shouldBeAnnotated} may
   * read {@link DefaultApplierElement#location}, which holds a single location only when the type
   * is traversed once per default. Such an applier is given every default and one traversal of the
   * type per default.
   *
   * @param applierClass {@link DefaultApplierElement} or a subclass of it
   * @return true if {@code applierClass} overrides {@code applyDefault}, {@code addAnnotation}, or
   *     {@code shouldBeAnnotated}
   */
  private static boolean applierIsCustomized(Class<?> applierClass) {
    return applierIsCustomizedCache.computeIfAbsent(
        applierClass,
        c ->
            isOverridden(c, DefaultApplierElement.class, "applyDefault", Default.class)
                || isOverridden(
                    c,
                    DefaultApplierElement.class,
                    "addAnnotation",
                    AnnotatedTypeMirror.class,
                    AnnotationMirror.class)
                || isOverridden(
                    c,
                    DefaultApplierElement.class,
                    "shouldBeAnnotated",
                    AnnotatedTypeMirror.class,
                    boolean.class));
  }

  /**
   * For each type factory class that has been used, whether it overrides {@link
   * AnnotatedTypeFactory#canonicalAnnotation(AnnotationMirror, TypeMirror)}.
   */
  private static final Map<Class<?>, Boolean> canonicalAnnotationIsTypeDependentCache =
      new ConcurrentHashMap<>();

  /**
   * Returns true if this type system canonicalizes an annotation differently depending on the type
   * that the annotation is applied to; that is, if the type factory overrides {@link
   * AnnotatedTypeFactory#canonicalAnnotation(AnnotationMirror, TypeMirror)}. If it does, then the
   * qualifier hierarchy that a {@link Default} lands in cannot be determined from the {@link
   * Default} alone.
   *
   * @return true if canonicalization depends on the type being annotated
   */
  private boolean canonicalAnnotationIsTypeDependent() {
    return canonicalAnnotationIsTypeDependentCache.computeIfAbsent(
        atypeFactory.getClass(),
        c ->
            isOverridden(
                c,
                AnnotatedTypeFactory.class,
                "canonicalAnnotation",
                AnnotationMirror.class,
                TypeMirror.class));
  }

  /**
   * Returns true if the given method is overridden; that is, if some class that is {@code subclass}
   * or a proper subclass of {@code baseClass} declares the method.
   *
   * @param subclass {@code baseClass} or a subclass of it
   * @param baseClass the class that declares the method being overridden
   * @param methodName the name of the method
   * @param parameterTypes the erased parameter types of the method
   * @return true if {@code subclass} overrides the method
   */
  private static boolean isOverridden(
      Class<?> subclass, Class<?> baseClass, String methodName, Class<?>... parameterTypes) {
    for (Class<?> c = subclass; c != null && c != baseClass; c = c.getSuperclass()) {
      try {
        Method unused = c.getDeclaredMethod(methodName, parameterTypes);
        return true;
      } catch (NoSuchMethodException e) {
        // Class c does not declare the method; look in the superclass of c.
      }
    }
    return false;
  }

  /**
   * Returns a new {@link DefaultApplierElement}. A subclass can override this method to use a
   * subclass of {@link DefaultApplierElement}.
   *
   * @param atypeFactory the type factory
   * @param annotationScope the element whose defaults are being applied
   * @param type the type to which to apply defaults
   * @param applyToTypeVar true if the default should be applied to the primary annotation of a
   *     local variable whose type is a type variable
   * @return a new {@link DefaultApplierElement}
   */
  protected DefaultApplierElement createDefaultApplierElement(
      AnnotatedTypeFactory atypeFactory,
      @Nullable Element annotationScope,
      AnnotatedTypeMirror type,
      boolean applyToTypeVar) {
    return new DefaultApplierElement(atypeFactory, annotationScope, type, applyToTypeVar);
  }

  /** A default applier element. */
  protected class DefaultApplierElement {

    /** The annotated type factory. */
    protected final AnnotatedTypeFactory atypeFactory;

    /** The scope of the default. */
    protected final @Nullable Element scope;

    /** The type to which to apply the default. */
    protected final AnnotatedTypeMirror type;

    /**
     * Location of the default currently being applied. (Should only be set by {@link
     * #applyDefaults}.)
     */
    protected TypeUseLocation location;

    /** The defaults to apply at each node. (Should only be set by {@link #applyDefaults}.) */
    protected Default[] defaults = new Default[0];

    /** Reused by {@link #applyDefault}, so that one default costs no array allocation. */
    private final Default[] singletonDefaults = new Default[1];

    /** The default element applier implementation. */
    protected final DefaultApplierElementImpl impl;

    /**
     * The top-level type variable to which the default may be applied, or null if no type variable
     * may be defaulted. Only a top-level type variable is defaulted, not a type variable nested in
     * its bounds. For example, in
     *
     * <pre>{@code
     * <T extends List<E>, E extends Object> void method() {
     *   T t;
     * }
     * }</pre>
     *
     * the primary annotation of {@code t} is defaulted, but not that of {@code E} in its upper
     * bound. This field is compared by reference to the type variables that are visited.
     */
    private final AnnotatedTypeVariable defaultableTypeVar;

    /**
     * Creates a new DefaultApplierElement.
     *
     * @param atypeFactory the annotated type factory
     * @param scope the scope of the default, or null if there is none
     * @param type the type to which to apply the default
     * @param applyToTypeVar if true, {@code type} is a type variable, and the default may be
     *     applied to it
     */
    @SuppressWarnings("nullness:initialization.fields.uninitialized") // applyDefault sets location
    public DefaultApplierElement(
        AnnotatedTypeFactory atypeFactory,
        @Nullable Element scope,
        AnnotatedTypeMirror type,
        boolean applyToTypeVar) {
      this.atypeFactory = atypeFactory;
      this.scope = scope;
      this.type = type;
      this.impl = new DefaultApplierElementImpl();
      this.defaultableTypeVar = applyToTypeVar ? (AnnotatedTypeVariable) type : null;
    }

    /**
     * Applies the default to the type.
     *
     * @param def default to apply
     */
    public void applyDefault(Default def) {
      // Set the location before the traversal, because shouldBeAnnotated may read it.
      this.location = def.location;
      singletonDefaults[0] = def;
      this.defaults = singletonDefaults;
      impl.visit(type, null);
    }

    /**
     * Apply every default in a precedence list to the type.
     *
     * <p>When the precedence list permits, this traverses the type once and applies every default
     * at each node, rather than traversing the type once per default.
     *
     * <p>It does not do so if this object's class overrides {@link #applyDefault}, {@link
     * #addAnnotation}, or {@link #shouldBeAnnotated}. Such an applier is instead given one
     * traversal of the type per default, so that the override runs for each default, and is given
     * even the defaults that {@link QualifierDefaults#minimizeDefaults} removed, because the
     * override may not have the semantics that removing them assumes.
     *
     * @param precedenceList the defaults to apply, in the order in which to apply them
     */
    public void applyDefaults(PrecedenceList precedenceList) {
      if (applierIsCustomized(getClass())) {
        for (Default def : precedenceList.allDefaults) {
          applyDefault(def);
        }
      } else if (defaultableTypeVar == null
          ? precedenceList.singlePassSafe
          : precedenceList.singlePassSafeForTypeVar) {
        if (precedenceList.defaults.length != 0) {
          this.defaults = precedenceList.defaults;
          impl.visit(type, null);
        }
      } else {
        for (Default def : precedenceList.defaults) {
          applyDefault(def);
        }
      }
    }

    /**
     * Returns true if the given qualifier should be applied to the given type. Currently we do not
     * apply defaults to void types, packages, wildcards, and type variables.
     *
     * @param type type to which qual would be applied
     * @return true if this application should proceed
     */
    protected boolean shouldBeAnnotated(AnnotatedTypeMirror type, boolean applyToTypeVar) {

      return !(type == null
          // TODO: executables themselves should not be annotated
          // For some reason h1h2checker-tests fails with this.
          // || type.getKind() == TypeKind.EXECUTABLE
          || type.getKind() == TypeKind.NONE
          || type.getKind() == TypeKind.WILDCARD
          || (type.getKind() == TypeKind.TYPEVAR && !applyToTypeVar)
          || type instanceof AnnotatedNoType);
    }

    /**
     * Adds the qualifier to the type if it does not already have an annotation in the same
     * hierarchy as qual.
     *
     * @param type type to which to add qual
     * @param qual annotation to add
     */
    protected void addAnnotation(AnnotatedTypeMirror type, AnnotationMirror qual) {
      // Add the default annotation, but only if no other annotation is present.
      if (type.getKind() != TypeKind.EXECUTABLE) {
        type.addMissingAnnotation(qual);
      }
    }

    /**
     * Applies {@link DefaultApplierElement#defaults} at every node of a type, where each default
     * applies.
     */
    protected class DefaultApplierElementImpl extends AnnotatedTypeScanner<Void, Void> {

      /** Creates a {@code DefaultApplierElementImpl}. */
      protected DefaultApplierElementImpl() {}

      @Override
      public Void scan(@FindDistinct AnnotatedTypeMirror t, Void p) {
        if (!shouldBeAnnotated(t, t == defaultableTypeVar)) {
          return super.scan(t, p);
        }

        // Some defaults only apply to the top level type.
        boolean isTopLevelType = t == type;
        for (Default def : defaults) {
          location = def.location;
          applyDefaultAtNode(t, def.anno, isTopLevelType);
        }

        return super.scan(t, p);
      }

      /**
       * Apply one default at one node of the type, without traversing below the node.
       *
       * @param t the node
       * @param qual the default's qualifier
       * @param isTopLevelType true if {@code t} is the type that defaults are being applied to
       */
      protected void applyDefaultAtNode(
          @FindDistinct AnnotatedTypeMirror t, AnnotationMirror qual, boolean isTopLevelType) {
        switch (location) {
          case FIELD -> {
            if (scope != null && scope.getKind() == ElementKind.FIELD && isTopLevelType) {
              addAnnotation(t, qual);
            }
          }
          case LOCAL_VARIABLE -> {
            if (scope != null
                && isTopLevelType
                && (scope.getKind() == ElementKind.LOCAL_VARIABLE
                    || (scope.getKind() == ElementKind.BINDING_VARIABLE
                        && !atypeFactory.isNestedBindingVariable(scope)))) {
              // TODO: how do we determine that we are in a cast or instanceof type?
              addAnnotation(t, qual);
            }
          }
          case RESOURCE_VARIABLE -> {
            if (scope != null
                && scope.getKind() == ElementKind.RESOURCE_VARIABLE
                && isTopLevelType) {
              addAnnotation(t, qual);
            }
          }
          case EXCEPTION_PARAMETER -> {
            if (scope != null
                && scope.getKind() == ElementKind.EXCEPTION_PARAMETER
                && isTopLevelType) {
              addAnnotation(t, qual);
              if (t.getKind() == TypeKind.UNION) {
                AnnotatedUnionType aut = (AnnotatedUnionType) t;
                // Also apply the default to the alternative types
                for (AnnotatedDeclaredType anno : aut.getAlternatives()) {
                  addAnnotation(anno, qual);
                }
              }
            }
          }
          case PARAMETER -> {
            if (scope != null && scope.getKind() == ElementKind.PARAMETER && isTopLevelType) {
              addAnnotation(t, qual);
            } else if (scope != null
                && (scope.getKind() == ElementKind.METHOD
                    || scope.getKind() == ElementKind.CONSTRUCTOR)
                && t.getKind() == TypeKind.EXECUTABLE
                && isTopLevelType) {

              for (AnnotatedTypeMirror atm : ((AnnotatedExecutableType) t).getParameterTypes()) {
                if (shouldBeAnnotated(atm, false)) {
                  addAnnotation(atm, qual);
                }
              }
            }
          }
          case RECEIVER -> {
            if (scope != null
                && scope.getKind() == ElementKind.PARAMETER
                && isTopLevelType
                && scope.getSimpleName().contentEquals("this")) {
              // TODO: comparison against "this" is ugly, won't work
              // for all possible names for receiver parameter.
              // Comparison to Names._this might be a bit faster.
              addAnnotation(t, qual);
            } else if (scope != null
                && (scope.getKind() == ElementKind.METHOD)
                && t.getKind() == TypeKind.EXECUTABLE
                && isTopLevelType) {

              AnnotatedDeclaredType receiver = ((AnnotatedExecutableType) t).getReceiverType();
              if (shouldBeAnnotated(receiver, false)) {
                addAnnotation(receiver, qual);
              }
            }
          }
          case RETURN -> {
            if (scope != null
                && scope.getKind() == ElementKind.METHOD
                && t.getKind() == TypeKind.EXECUTABLE
                && isTopLevelType) {
              AnnotatedTypeMirror returnType = ((AnnotatedExecutableType) t).getReturnType();
              if (shouldBeAnnotated(returnType, false)) {
                addAnnotation(returnType, qual);
              }
            }
          }
          case CONSTRUCTOR_RESULT -> {
            if (scope != null
                && scope.getKind() == ElementKind.CONSTRUCTOR
                && t.getKind() == TypeKind.EXECUTABLE
                && isTopLevelType) {
              // This is the return type of a constructor declaration (not a
              // constructor invocation).
              AnnotatedTypeMirror returnType = ((AnnotatedExecutableType) t).getReturnType();
              if (shouldBeAnnotated(returnType, false)) {
                addAnnotation(returnType, qual);
              }
            }
          }
          case IMPLICIT_LOWER_BOUND -> {
            if (isLowerBound && boundType.isOneOf(BoundType.UNBOUNDED, BoundType.UPPER)) {
              addAnnotation(t, qual);
            }
          }
          case EXPLICIT_LOWER_BOUND -> {
            if (isLowerBound && boundType.isOneOf(BoundType.LOWER)) {
              addAnnotation(t, qual);
            }
          }
          case LOWER_BOUND -> {
            if (isLowerBound) {
              addAnnotation(t, qual);
            }
          }
          case IMPLICIT_UPPER_BOUND -> {
            if (isUpperBound && boundType.isOneOf(BoundType.UNBOUNDED, BoundType.LOWER)) {
              addAnnotation(t, qual);
            }
          }
          case EXPLICIT_UPPER_BOUND -> {
            if (isUpperBound && boundType.isOneOf(BoundType.UPPER)) {
              addAnnotation(t, qual);
            }
          }
          case UPPER_BOUND -> {
            if (this.isUpperBound) {
              addAnnotation(t, qual);
            }
          }
          case OTHERWISE, ALL ->
              // TODO: forbid ALL if anything else was given.
              addAnnotation(t, qual);
          default ->
              throw new BugInCF(
                  "QualifierDefaults.DefaultApplierElement: unhandled location: " + location);
        }
      }

      @Override
      public void reset() {
        super.reset();
        impl.isLowerBound = false;
        impl.isUpperBound = false;
        impl.boundType = BoundType.UNBOUNDED;
      }

      /** True if the lower bound of a type variable or wildcard is currently being defaulted. */
      private boolean isLowerBound = false;

      /** True if the upper bound of a type variable or wildcard is currently being defaulted. */
      private boolean isUpperBound = false;

      /** The bound type of the wildcard or type variable that is currently being defaulted. */
      private BoundType boundType = BoundType.UNBOUNDED;

      /** The declared types that enclose the type being scanned, innermost first. */
      private final ArrayDeque<AnnotatedDeclaredType> enclosingDeclaredTypes = new ArrayDeque<>();

      @Override
      public Void visitDeclared(AnnotatedDeclaredType type, Void p) {
        enclosingDeclaredTypes.addFirst(type);
        try {
          return super.visitDeclared(type, p);
        } finally {
          enclosingDeclaredTypes.removeFirst();
        }
      }

      @Override
      public Void visitTypeVariable(AnnotatedTypeVariable type, Void p) {
        if (visitedNodes.containsKey(type)) {
          return visitedNodes.get(type);
        }

        visitBounds(type, type.getUpperBound(), type.getLowerBound(), p);
        return null;
      }

      @Override
      public Void visitWildcard(AnnotatedWildcardType type, Void p) {
        if (visitedNodes.containsKey(type)) {
          return visitedNodes.get(type);
        }

        visitBounds(type, type.getExtendsBound(), type.getSuperBound(), p);
        return null;
      }

      /**
       * Visits the bounds of a type variable or a wildcard and potentially applies qual to those
       * bounds. This method will also update the boundType, isLowerBound, and isUpperBound fields.
       *
       * @param boundedType the type variable or wildcard whose bounds to visit
       * @param upperBound the upper bound of {@code boundedType}
       * @param lowerBound the lower bound of {@code boundedType}
       * @param p the visitor parameter (always null)
       */
      protected void visitBounds(
          AnnotatedTypeMirror boundedType,
          AnnotatedTypeMirror upperBound,
          AnnotatedTypeMirror lowerBound,
          Void p) {

        boolean prevIsUpperBound = isUpperBound;
        boolean prevIsLowerBound = isLowerBound;
        BoundType prevBoundType = boundType;

        boundType = getBoundType(boundedType, enclosingDeclaredTypes.peekFirst());

        try {
          isLowerBound = true;
          isUpperBound = false;
          scanAndReduce(lowerBound, p, null);

          visitedNodes.put(type, null);

          isLowerBound = false;
          isUpperBound = true;
          scanAndReduce(upperBound, p, null);

          visitedNodes.put(type, null);

        } finally {
          isUpperBound = prevIsUpperBound;
          isLowerBound = prevIsLowerBound;
          boundType = prevBoundType;
        }
      }
    }
  }

  /**
   * Specifies whether the type variable or wildcard has an explicit upper bound (UPPER), an
   * explicit lower bound (LOWER), or no explicit bounds (UNBOUNDED).
   */
  protected enum BoundType {

    /** Indicates an upper-bounded type variable or wildcard. */
    UPPER,

    /** Indicates a lower-bounded type variable or wildcard. */
    LOWER,

    /**
     * Neither bound is specified; BOTH are implicit. (If a type variable is declared in bytecode
     * and the type of the upper bound is Object, then the checker assumes that the bound was not
     * explicitly written in source code.)
     */
    UNBOUNDED;

    public boolean isOneOf(BoundType... choices) {
      for (BoundType choice : choices) {
        if (this == choice) {
          return true;
        }
      }

      return false;
    }
  }

  /**
   * Returns the boundType for type.
   *
   * @param type the type whose boundType is returned. type must be an AnnotatedWildcardType or
   *     AnnotatedTypeVariable.
   * @param enclosingType a declared type of which {@code type} might be a type argument, or null
   * @return the boundType for type
   */
  private BoundType getBoundType(
      AnnotatedTypeMirror type, @Nullable AnnotatedDeclaredType enclosingType) {
    if (type instanceof AnnotatedTypeVariable atv) {
      return getTypeVarBoundType(atv);
    }

    if (type instanceof AnnotatedWildcardType awt) {
      return getWildcardBoundType(awt, enclosingType);
    }

    throw new BugInCF("Unexpected type kind: type=" + type);
  }

  /**
   * Returns the bound type of the input typeVar.
   *
   * @param typeVar the type variable
   * @return the bound type of the input typeVar
   */
  private BoundType getTypeVarBoundType(AnnotatedTypeVariable typeVar) {
    return getTypeVarBoundType((TypeParameterElement) typeVar.getUnderlyingType().asElement());
  }

  /**
   * Returns the boundType (UPPER or UNBOUNDED) of the declaration of typeParamElem.
   *
   * @param typeParamElem the type parameter element
   * @return the boundType (UPPER or UNBOUNDED) of the declaration of typeParamElem
   */
  // Results are cached in {@link #elementToBoundType}.
  private BoundType getTypeVarBoundType(TypeParameterElement typeParamElem) {
    BoundType prev = elementToBoundType.get(typeParamElem);
    if (prev != null) {
      return prev;
    }

    TreePath declaredTypeVarEle = atypeFactory.getTreeUtils().getPath(typeParamElem);
    Tree typeParamDecl = declaredTypeVarEle == null ? null : declaredTypeVarEle.getLeaf();

    final BoundType boundType;
    if (typeParamDecl == null) {
      // This is not only for elements from binaries, but also
      // when the compilation unit is no-longer available.
      if (typeParamElem.getBounds().size() == 1
          && TypesUtils.isObject(typeParamElem.getBounds().get(0))) {
        // If the bound was Object, then it may or may not have been explicitly written.
        // Assume that it was not.
        boundType = BoundType.UNBOUNDED;
      } else {
        // The bound is not Object, so it must have been explicitly written and thus the
        // type variable has an upper bound.
        boundType = BoundType.UPPER;
      }

    } else {
      if (typeParamDecl instanceof TypeParameterTree tptree) {

        List<? extends Tree> bnds = tptree.getBounds();
        if (bnds != null && !bnds.isEmpty()) {
          boundType = BoundType.UPPER;
        } else {
          boundType = BoundType.UNBOUNDED;
        }
      } else {
        throw new BugInCF(
            StringsP.joinLines(
                "Unexpected tree type for typeVar Element:",
                "typeParamElem=" + typeParamElem,
                typeParamDecl));
      }
    }

    elementToBoundType.put(typeParamElem, boundType);
    return boundType;
  }

  /**
   * Returns the BoundType of wildcardType. If it is unbounded, uses the type parameter to which it
   * is an argument.
   *
   * <p>If the declared type of which {@code wildcardType} is a type argument is known, call {@link
   * #getWildcardBoundType(AnnotatedWildcardType, AnnotatedDeclaredType)} instead, which determines
   * the type parameter more reliably.
   *
   * @param wildcardType the annotated wildcard type
   * @return the BoundType of wildcardType. If it is unbounded, uses the type parameter to which it
   *     is an argument
   */
  public BoundType getWildcardBoundType(AnnotatedWildcardType wildcardType) {
    return getWildcardBoundType(wildcardType, null);
  }

  /**
   * Returns the BoundType of annotatedWildcard. If it is unbounded, use the type parameter to which
   * its an argument.
   *
   * @param wildcardType the annotated wildcard type
   * @param enclosingType a declared type of which {@code wildcardType} might be a type argument, or
   *     null
   * @return the BoundType of annotatedWildcard. If it is unbounded, use the type parameter to which
   *     its an argument
   */
  public BoundType getWildcardBoundType(
      AnnotatedWildcardType wildcardType, @Nullable AnnotatedDeclaredType enclosingType) {
    if (AnnotatedTypes.hasNoExplicitBound(wildcardType)) {
      TypeParameterElement e = AnnotatedTypes.wildcardToTypeParam(wildcardType, enclosingType);
      if (e != null) {
        return getTypeVarBoundType(e);
      } else {
        return BoundType.UNBOUNDED;
      }
    } else if (AnnotatedTypes.hasExplicitSuperBound(wildcardType)) {
      return BoundType.LOWER;
    } else {
      return BoundType.UPPER;
    }
  }
}
