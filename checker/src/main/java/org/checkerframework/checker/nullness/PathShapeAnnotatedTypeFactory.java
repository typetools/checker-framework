package org.checkerframework.checker.nullness;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import java.io.File;
import java.lang.annotation.Annotation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.UnionType;
import javax.lang.model.type.WildcardType;
import org.checkerframework.checker.nullness.qual.HasName;
import org.checkerframework.checker.nullness.qual.HasParent;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PathShapeBottom;
import org.checkerframework.checker.nullness.qual.PolyPathShape;
import org.checkerframework.checker.nullness.qual.UnknownPathShape;
import org.checkerframework.common.basetype.BaseAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.treeannotator.ListTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.framework.type.visitor.AnnotatedTypeScanner;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/** The type factory for the Path Shape Checker. */
public class PathShapeAnnotatedTypeFactory extends BaseAnnotatedTypeFactory {

  /** The @{@link UnknownPathShape} annotation. */
  /*package-private*/ final AnnotationMirror UNKNOWN_PATH_SHAPE =
      AnnotationBuilder.fromClass(elements, UnknownPathShape.class);

  /** The @{@link HasName} annotation. */
  /*package-private*/ final AnnotationMirror HAS_NAME =
      AnnotationBuilder.fromClass(elements, HasName.class);

  /** The @{@link HasParent} annotation. */
  /*package-private*/ final AnnotationMirror HAS_PARENT =
      AnnotationBuilder.fromClass(elements, HasParent.class);

  /** The @{@link PolyPathShape} annotation. */
  private final AnnotationMirror POLY_PATH_SHAPE =
      AnnotationBuilder.fromClass(elements, PolyPathShape.class);

  /** The @{@link PathShapeBottom} annotation. */
  /*package-private*/ final AnnotationMirror PATH_SHAPE_BOTTOM =
      AnnotationBuilder.fromClass(elements, PathShapeBottom.class);

  /** The {@code java.nio.file.Path} interface. */
  /*package-private*/ final TypeElement pathElement =
      ElementUtils.getTypeElement(processingEnv, Path.class);

  /** The {@code java.nio.file.Paths} class. */
  /*package-private*/ final TypeElement pathsElement =
      ElementUtils.getTypeElement(processingEnv, Paths.class);

  /** The {@code java.io.File} class. */
  /*package-private*/ final TypeElement fileElement =
      ElementUtils.getTypeElement(processingEnv, File.class);

  /** The {@code Path.getParent()} method. */
  private final ExecutableElement pathGetParent =
      TreeUtils.getMethod(Path.class, "getParent", 0, processingEnv);

  /** The {@code Path.getFileName()} method. */
  private final ExecutableElement pathGetFileName =
      TreeUtils.getMethod(Path.class, "getFileName", 0, processingEnv);

  /** The {@code File.getParent()} method. */
  private final ExecutableElement fileGetParent =
      TreeUtils.getMethod(File.class, "getParent", 0, processingEnv);

  /** The {@code File.getParentFile()} method. */
  private final ExecutableElement fileGetParentFile =
      TreeUtils.getMethod(File.class, "getParentFile", 0, processingEnv);

  /** The {@code Files.isRegularFile(Path, LinkOption...)} method. */
  /*package-private*/ final ExecutableElement filesIsRegularFile =
      TreeUtils.getMethod(Files.class, "isRegularFile", 2, processingEnv);

  /** The {@code File.isFile()} method. */
  /*package-private*/ final ExecutableElement fileIsFile =
      TreeUtils.getMethod(File.class, "isFile", 0, processingEnv);

  /**
   * Creates a new PathShapeAnnotatedTypeFactory.
   *
   * @param checker the associated checker
   */
  @SuppressWarnings("this-escape")
  public PathShapeAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);
    this.postInit();
  }

  @Override
  protected Set<Class<? extends Annotation>> createSupportedTypeQualifiers() {
    return new LinkedHashSet<>(
        Arrays.asList(
            UnknownPathShape.class,
            HasName.class,
            HasParent.class,
            PathShapeBottom.class,
            PolyPathShape.class));
  }

  /** Returns false. Redundancy in the path shape hierarchy is not worth warning about. */
  @Override
  public boolean shouldWarnIfStubRedundantWithBytecode() {
    return false;
  }

  // ///////////////////////////////////////////////////////////////////////////
  // Determining whether a class uses paths
  //

  /** A cache for {@link #isPathOrFile}. */
  private final Map<TypeElement, Boolean> isPathOrFileCache = new HashMap<>();

  /**
   * Returns true if the given tree uses paths: some tree within it has a type that mentions a
   * {@code Path} or a {@code File}, or is a path shape qualifier, or overrides or refers to a
   * declaration that has a path shape contract.
   *
   * @param tree a tree
   * @return true if {@code tree} uses paths
   */
  /*package-private*/ boolean usesPaths(Tree tree) {
    // Types that have been examined, to avoid infinite recursion through type variable bounds such
    // as `T extends Comparable<T>`.
    Set<TypeMirror> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    class UsesPathsScanner extends TreeScanner<Void, Void> {
      // True if a tree whose type mentions a path has been found.
      boolean found = false;

      @Override
      public Void scan(Tree t, Void p) {
        // Once a use of a path has been found, return immediately without descending.
        if (found || t == null) {
          return null;
        }
        TypeMirror type = TreeUtils.typeOf(t);
        if ((type != null && mentionsPathOrFile(type, visited)) || usesPathShapeContract(t)) {
          found = true;
          return null;
        }
        return super.scan(t, p);
      }
    }
    UsesPathsScanner scanner = new UsesPathsScanner();
    scanner.scan(tree, null);
    return scanner.found;
  }

  /**
   * Returns true if the given tree is, overrides, or refers to, a member with a path shape
   * contract, such as a method whose return type is {@code @HasName Object}. A lambda or method
   * reference refers to the method of its functional interface, and a method reference also refers
   * to the method that it names. Such a tree must be checked even if it mentions no {@code Path} or
   * {@code File} type and writes no path shape qualifier.
   *
   * <p>This method examines a member's type only as declared. A qualifier might appear only in the
   * member's type as a member of the receiver's type. For example, given {@code class NamedBox
   * extends Box<@HasName Object>}, the declared type of {@code Box.put(T)} contains no qualifier,
   * but its type as a member of {@code NamedBox} does. In that case, {@link #mentionsPathOrFile}
   * returns true for the receiver's type.
   *
   * @param tree a tree
   * @return true if {@code tree} is, overrides, or refers to, a member with a path shape contract
   */
  private boolean usesPathShapeContract(Tree tree) {
    switch (tree.getKind()) {
      case METHOD -> {
        ExecutableElement method = TreeUtils.elementFromDeclaration((MethodTree) tree);
        if (method == null) {
          // The method's contract cannot be inspected, so conservatively check the class.
          return true;
        }
        // The method's own contract, which may come from a default even if no qualifier is written.
        if (hasPathShapeContract(method)) {
          return true;
        }
        for (ExecutableElement overridden :
            AnnotatedTypes.overriddenMethods(elements, this, method).values()) {
          if (hasPathShapeContract(overridden)) {
            return true;
          }
        }
        return false;
      }
      case METHOD_INVOCATION -> {
        return hasPathShapeContract(TreeUtils.elementFromUse((MethodInvocationTree) tree));
      }
      case NEW_CLASS -> {
        return hasPathShapeContract(TreeUtils.elementFromUse((NewClassTree) tree));
      }
      case LAMBDA_EXPRESSION -> {
        // The lambda body is checked against the functional interface method's contract.
        return hasPathShapeContract(TreeUtils.findFunction(tree, processingEnv));
      }
      case MEMBER_REFERENCE -> {
        // The referenced method is checked against the functional interface method's contract.
        return hasPathShapeContract(TreeUtils.findFunction(tree, processingEnv))
            || hasPathShapeContract(TreeUtils.elementFromUse((MemberReferenceTree) tree));
      }
      case IDENTIFIER, MEMBER_SELECT -> {
        ExpressionTree expr = (ExpressionTree) tree;
        // javac represents `this`, `super`, class literals, and array lengths as fields.
        if (TreeUtils.isExplicitThisDereference(expr)
            || TreeUtils.isClassLiteral(expr)
            || TreeUtils.isArrayLengthAccess(expr)) {
          return false;
        }
        Element elt = TreeUtils.elementFromTree(expr);
        return elt != null
            && elt.getKind().isField()
            && !elt.getSimpleName().contentEquals("super")
            && hasPathShapeContract(elt);
      }
      case VARIABLE -> {
        // A variable's declared type, which may come from a default even if no qualifier is
        // written, constrains its initializer and the values assigned to it.  This applies to
        // local variables as well as to fields, because a default may apply to local variables.
        VariableElement variable = TreeUtils.elementFromDeclaration((VariableTree) tree);
        if (variable == null) {
          // The variable's type cannot be inspected, so conservatively check the class.
          return true;
        }
        return hasPathShapeContract(variable);
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Returns true if the given member has a path shape contract: its declared type contains a path
   * shape qualifier, or it is a method or constructor with a precondition or postcondition about a
   * path shape qualifier, such as {@code @RequiresQualifier(expression = "this.p", qualifier =
   * HasName.class)}.
   *
   * @param member a method, constructor, field, or variable
   * @return true if {@code member} has a path shape contract
   */
  private boolean hasPathShapeContract(Element member) {
    // Unlike fromElement, getAnnotatedType applies defaults, such as those from @DefaultQualifier.
    return containsPathShapeQualifier(getAnnotatedType(member))
        || (member instanceof ExecutableElement method
            && !getContractsFromMethod().getContracts(method).isEmpty());
  }

  /**
   * Returns true if the given type contains a path shape qualifier other than {@code
   * UnknownPathShape}. As the primary qualifier of a lower bound, {@code PathShapeBottom} is
   * ignored, because it is the default for implicit lower bounds, which appear in every generic
   * type, and it does not restrict a lower bound. Elsewhere, including on an upper bound or within
   * a type argument of a lower bound, {@code PathShapeBottom} is restrictive.
   *
   * @param type a type
   * @return true if {@code type} contains a qualifier such as {@code @HasName}
   */
  private boolean containsPathShapeQualifier(AnnotatedTypeMirror type) {
    return containsPathShapeQualifierScanner.visit(type, false);
  }

  /**
   * The scanner used by {@link #containsPathShapeQualifier}. Its parameter is true when scanning a
   * lower bound itself, and false when scanning a component of one, such as a type argument.
   */
  private final AnnotatedTypeScanner<Boolean, Boolean> containsPathShapeQualifierScanner =
      new AnnotatedTypeScanner<>(Boolean::logicalOr, false) {
        @Override
        protected Boolean scan(AnnotatedTypeMirror type, Boolean inLowerBound) {
          AnnotationMirror qualifier = type.getPrimaryAnnotationInHierarchy(UNKNOWN_PATH_SHAPE);
          if (qualifier != null
              && (AnnotationUtils.areSame(qualifier, HAS_NAME)
                  || AnnotationUtils.areSame(qualifier, HAS_PARENT)
                  || AnnotationUtils.areSame(qualifier, POLY_PATH_SHAPE)
                  || (!inLowerBound && AnnotationUtils.areSame(qualifier, PATH_SHAPE_BOTTOM)))) {
            return true;
          }
          // The components of a lower bound, such as its type arguments, are not lower bounds.
          return super.scan(type, false);
        }

        @Override
        public Boolean visitTypeVariable(AnnotatedTypeVariable type, Boolean inLowerBound) {
          Boolean previous = visitedNodes.get(type);
          if (previous != null) {
            return previous;
          }
          visitedNodes.put(type, false);
          boolean result = scan(type.getLowerBound(), true) || scan(type.getUpperBound(), false);
          visitedNodes.put(type, result);
          return result;
        }

        @Override
        public Boolean visitWildcard(AnnotatedWildcardType type, Boolean inLowerBound) {
          Boolean previous = visitedNodes.get(type);
          if (previous != null) {
            return previous;
          }
          visitedNodes.put(type, false);
          boolean result = scan(type.getExtendsBound(), false) || scan(type.getSuperBound(), true);
          visitedNodes.put(type, result);
          return result;
        }
      };

  /**
   * Returns true if the given type mentions a {@code Path} or a {@code File}: it is a subtype of
   * one of them, or a part of it (such as a type argument, an array component type, a bound, or a
   * parameter or return type) mentions one of them. Also returns true for a path shape qualifier,
   * so that a class that writes one is checked, and for a class whose declaration contains a path
   * shape qualifier in a type parameter bound or a supertype.
   *
   * @param type a type
   * @param visited types that have already been examined; is side-effected by this method
   * @return true if {@code type} mentions a {@code Path} or a {@code File}
   */
  private boolean mentionsPathOrFile(TypeMirror type, Set<TypeMirror> visited) {
    if (!visited.add(type)) {
      return false;
    }
    switch (type.getKind()) {
      case DECLARED -> {
        DeclaredType declaredType = (DeclaredType) type;
        TypeElement typeElt = (TypeElement) declaredType.asElement();
        return isPathOrFile(typeElt)
            || mentionsAny(declaredType.getTypeArguments(), visited)
            || hasPathShapeInDeclaration(typeElt);
      }
      case ARRAY -> {
        return mentionsPathOrFile(((ArrayType) type).getComponentType(), visited);
      }
      case WILDCARD -> {
        WildcardType wildcard = (WildcardType) type;
        return (wildcard.getExtendsBound() != null
                && mentionsPathOrFile(wildcard.getExtendsBound(), visited))
            || (wildcard.getSuperBound() != null
                && mentionsPathOrFile(wildcard.getSuperBound(), visited));
      }
      case TYPEVAR -> {
        TypeVariable typeVar = (TypeVariable) type;
        return mentionsPathOrFile(typeVar.getUpperBound(), visited)
            || mentionsPathOrFile(typeVar.getLowerBound(), visited);
      }
      case INTERSECTION -> {
        return mentionsAny(((IntersectionType) type).getBounds(), visited);
      }
      case UNION -> {
        return mentionsAny(((UnionType) type).getAlternatives(), visited);
      }
      case EXECUTABLE -> {
        ExecutableType methodType = (ExecutableType) type;
        return mentionsPathOrFile(methodType.getReturnType(), visited)
            || mentionsAny(methodType.getParameterTypes(), visited);
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Returns true if any of the given types mentions a {@code Path} or a {@code File}.
   *
   * @param types types
   * @param visited types that have already been examined; is side-effected by this method
   * @return true if any of {@code types} mentions a {@code Path} or a {@code File}
   */
  private boolean mentionsAny(List<? extends TypeMirror> types, Set<TypeMirror> visited) {
    for (TypeMirror type : types) {
      if (mentionsPathOrFile(type, visited)) {
        return true;
      }
    }
    return false;
  }

  /** A cache for {@link #hasPathShapeInDeclaration}. */
  private final Map<TypeElement, Boolean> hasPathShapeInDeclarationCache = new HashMap<>();

  /**
   * Returns true if the declaration of the given class, or of one of its supertypes, contains a
   * path shape qualifier in either of these locations. A use of such a class must be checked.
   *
   * <ul>
   *   <li>a type parameter bound, as in {@code class RequiresNamed<T extends @HasName Object>},
   *       because the type arguments of a use of the class must be within the bounds
   *   <li>a supertype, as in {@code class NamedBox extends Box<@HasName Object>}, because the
   *       qualifier appears in the types of inherited members, and {@code NamedBox} is not a
   *       subtype of {@code Box<Object>}
   * </ul>
   *
   * @param clazz a class
   * @return true if the declaration of {@code clazz} or of one of its supertypes contains a path
   *     shape qualifier in a type parameter bound or a supertype
   */
  private boolean hasPathShapeInDeclaration(TypeElement clazz) {
    Boolean result = hasPathShapeInDeclarationCache.get(clazz);
    if (result == null) {
      result = computeHasPathShapeInDeclaration(clazz);
      hasPathShapeInDeclarationCache.put(clazz, result);
    }
    return result;
  }

  /**
   * Computes the result of {@link #hasPathShapeInDeclaration}, without looking up {@code clazz} in
   * the cache.
   *
   * @param clazz a class
   * @return true if the declaration of {@code clazz} or of one of its supertypes contains a path
   *     shape qualifier in a type parameter bound or a supertype
   */
  private boolean computeHasPathShapeInDeclaration(TypeElement clazz) {
    for (TypeParameterElement typeParam : clazz.getTypeParameters()) {
      if (containsPathShapeQualifier(getAnnotatedType(typeParam))) {
        return true;
      }
    }
    for (AnnotatedDeclaredType supertype : getAnnotatedType(clazz).directSupertypes()) {
      if (containsPathShapeQualifier(supertype)
          || hasPathShapeInDeclaration((TypeElement) supertype.getUnderlyingType().asElement())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given class is a subtype of {@code Path} or {@code File}, or is a path
   * shape qualifier.
   *
   * @param clazz a class
   * @return true if {@code clazz} is a subtype of {@code Path} or {@code File}, or is a path shape
   *     qualifier
   */
  private boolean isPathOrFile(TypeElement clazz) {
    Boolean result = isPathOrFileCache.get(clazz);
    if (result == null) {
      TypeMirror erased = types.erasure(clazz.asType());
      result =
          types.isSubtype(erased, types.erasure(pathElement.asType()))
              || types.isSubtype(erased, fileElement.asType())
              || isSupportedQualifier(clazz.getQualifiedName().toString());
      isPathOrFileCache.put(clazz, result);
    }
    return result;
  }

  @Override
  protected TreeAnnotator createTreeAnnotator() {
    return new ListTreeAnnotator(super.createTreeAnnotator(), new PathShapeTreeAnnotator(this));
  }

  @Override
  public CFTransfer createFlowTransferFunction(
      CFAbstractAnalysis<CFValue, CFStore, CFTransfer> analysis) {
    return new PathShapeTransfer(analysis);
  }

  // ///////////////////////////////////////////////////////////////////////////
  // Conversions between qualifiers and path shapes
  //

  /**
   * Returns the qualifier that corresponds to the given path shape.
   *
   * @param shape a path shape
   * @return the qualifier that corresponds to {@code shape}
   */
  /*package-private*/ AnnotationMirror toQualifier(PathShape shape) {
    return switch (shape) {
      case UNKNOWN -> UNKNOWN_PATH_SHAPE;
      case HAS_NAME -> HAS_NAME;
      case HAS_PARENT -> HAS_PARENT;
      case BOTTOM -> PATH_SHAPE_BOTTOM;
    };
  }

  /**
   * Returns the path shape that the given qualifier guarantees.
   *
   * @param qualifier a qualifier in the Path Shape hierarchy, or null
   * @return the path shape that {@code qualifier} guarantees
   */
  private PathShape toPathShape(@Nullable AnnotationMirror qualifier) {
    if (qualifier == null) {
      return PathShape.UNKNOWN;
    } else if (qualHierarchy.isSubtypeQualifiersOnly(qualifier, HAS_PARENT)) {
      return PathShape.HAS_PARENT;
    } else if (qualHierarchy.isSubtypeQualifiersOnly(qualifier, HAS_NAME)) {
      return PathShape.HAS_NAME;
    } else {
      return PathShape.UNKNOWN;
    }
  }

  /**
   * Returns the path shape of the given type.
   *
   * @param type the type of a {@code Path} or {@code File} expression
   * @return the path shape of {@code type}
   */
  /*package-private*/ PathShape getPathShape(AnnotatedTypeMirror type) {
    return toPathShape(type.getAnnotationInHierarchy(UNKNOWN_PATH_SHAPE));
  }

  /**
   * Returns the path shape of the given expression.
   *
   * @param tree a {@code Path} or {@code File} expression
   * @return the path shape of {@code tree}
   */
  /*package-private*/ PathShape getPathShape(ExpressionTree tree) {
    return getPathShape(getAnnotatedType(tree));
  }

  /**
   * Returns the path shape of the given expression, which is a {@code Path} or a {@code String}
   * that is converted to a {@code Path}. A {@code String} has a known path shape only if it is a
   * compile-time constant.
   *
   * @param tree a {@code Path} or {@code String} expression
   * @return the path shape of {@code tree}, or of the {@code Path} that is made from it
   */
  /*package-private*/ PathShape getPathShapeOfPathOrString(ExpressionTree tree) {
    if (TypesUtils.isString(TreeUtils.typeOf(tree))) {
      String constant = TreeUtils.stringConstantValue(tree);
      return constant == null ? PathShape.UNKNOWN : PathStringToPathShape.forPath(constant);
    }
    return getPathShape(tree);
  }

  // ///////////////////////////////////////////////////////////////////////////
  // Refinement
  //

  /**
   * Refines the given type to the given path shape, if that is more specific than its current
   * qualifier.
   *
   * @param type a type; is side-effected by this method
   * @param shape a path shape
   */
  /*package-private*/ void refine(AnnotatedTypeMirror type, PathShape shape) {
    if (shape == PathShape.UNKNOWN) {
      return;
    }
    AnnotationMirror qualifier = toQualifier(shape);
    AnnotationMirror existing = type.getPrimaryAnnotationInHierarchy(qualifier);
    if (existing == null || qualHierarchy.isSubtypeQualifiersOnly(qualifier, existing)) {
      type.replaceAnnotation(qualifier);
    }
  }

  // ///////////////////////////////////////////////////////////////////////////
  // Method identification
  //

  /**
   * Returns true if the given method invocation returns a non-null value because of the path shape
   * of its receiver. That is, it is an invocation of {@code Path.getParent()}, {@code
   * File.getParent()}, or {@code File.getParentFile()} on a {@code @HasParent} receiver, or of
   * {@code Path.getFileName()} on a {@code @HasName} receiver.
   *
   * @param tree a method invocation
   * @param method the method that {@code tree} invokes
   * @return true if {@code tree} returns a non-null value because of the path shape of its receiver
   */
  public boolean returnsNonNullPathComponent(MethodInvocationTree tree, ExecutableElement method) {
    PathShape required;
    if (method.equals(pathGetParent)
        || method.equals(fileGetParent)
        || method.equals(fileGetParentFile)) {
      required = PathShape.HAS_PARENT;
    } else if (method.equals(pathGetFileName)) {
      required = PathShape.HAS_NAME;
    } else {
      return false;
    }
    AnnotatedTypeMirror receiverType = getReceiverType(tree);
    return receiverType != null && getPathShape(receiverType).compareTo(required) >= 0;
  }
}
