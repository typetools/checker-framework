package org.checkerframework.framework.util.typeinference8.util;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Types;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.TypeHierarchy;
import org.checkerframework.framework.type.visitor.DoubleAnnotatedTypeScanner;
import org.checkerframework.framework.type.visitor.SimpleAnnotatedTypeScanner;
import org.checkerframework.framework.util.typeinference8.InvocationTypeInference;
import org.checkerframework.framework.util.typeinference8.types.AbstractType;
import org.checkerframework.framework.util.typeinference8.types.InferenceFactory;
import org.checkerframework.framework.util.typeinference8.types.ProperType;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * An object to pass around for use during invocation type inference. One context is created per
 * top-level invocation expression.
 */
public class Java8InferenceContext {

  /**
   * Path to the top level expression whose type arguments are inferred. This is the only mutable
   * field in this class; see {@link #setPathToExpression}.
   */
  private TreePath pathToExpression;

  /** javax.annotation.processing.ProcessingEnvironment */
  public final ProcessingEnvironment env;

  /** ProperType for java.lang.Object. */
  public final ProperType object;

  /** Invocation type inference object. */
  public final InvocationTypeInference inference;

  /** com.sun.tools.javac.code.Types */
  public final Types types;

  /** javax.lang.model.util.Types */
  public final javax.lang.model.util.Types modelTypes;

  /** The type of class that encloses the top level expression whose type arguments are inferred. */
  public final DeclaredType enclosingType;

  /**
   * Previously created type variable to inference variable maps, stored as a map from invocation
   * expression to Theta.
   */
  public final Map<ExpressionTree, Theta> maps;

  /** Number of non-capture variables in this inference problem. */
  private int variableCount = 1;

  /** Number of capture variables in this inference problem. */
  private int captureVariableCount = 1;

  /** Number of qualifier variables in this inference problem. */
  private int qualifierVarCount = 1;

  /** TypeMirror for java.lang.Error. */
  public final TypeMirror error;

  /** TypeMirror for java.lang.RuntimeException. */
  public final TypeMirror runtimeException;

  /** The inference factory. */
  public final InferenceFactory inferenceTypeFactory;

  /** The annotated type factory. */
  public final AnnotatedTypeFactory typeFactory;

  /**
   * If true, then the target type of the initializer of a local variable whose type is a type
   * variable is the type of the local variable with the local-variable default applied. See {@link
   * InferenceFactory#localVariableDefaultChangesTargetType}.
   */
  public final boolean useLocalVariableDefault;

  /**
   * Scans a type for a polymorphic primary annotation. One scanner serves every call, because
   * {@link
   * org.checkerframework.framework.type.visitor.AnnotatedTypeScanner#visit(org.checkerframework.framework.type.AnnotatedTypeMirror)}
   * resets it.
   */
  private final SimpleAnnotatedTypeScanner<Boolean, Void> polymorphicQualifierScanner;

  /**
   * Replaces each polymorphic primary annotation in one of two types by the annotation at the same
   * position and in the same qualifier hierarchy in the other type. One scanner serves every call,
   * because {@link
   * org.checkerframework.framework.type.visitor.AnnotatedTypeScanner#visit(org.checkerframework.framework.type.AnnotatedTypeMirror,
   * Object)} resets it.
   */
  private final DoubleAnnotatedTypeScanner<Void> polymorphicQualifierReplacer;

  /**
   * The value of {@link AbstractType#inferenceProblemHashCode()} for an {@link AbstractType} of
   * this inference problem whose {@link AbstractType#ignoreAnnotations} field is true.
   */
  private final int inferenceProblemHashIgnoringAnnotations;

  /**
   * The value of {@link AbstractType#inferenceProblemHashCode()} for an {@link AbstractType} of
   * this inference problem whose {@link AbstractType#ignoreAnnotations} field is false.
   */
  private final int inferenceProblemHashNotIgnoringAnnotations;

  /**
   * Returns a hash code for the fields that {@link AbstractType#sameInferenceProblem} compares.
   * Those fields are final, so an {@link AbstractType} of this inference problem has one of only
   * two values: this is computed once per context rather than once per {@link AbstractType}.
   *
   * @param ignoreAnnotations the value of {@link AbstractType#ignoreAnnotations}
   * @return a hash code for the fields that {@link AbstractType#sameInferenceProblem} compares
   */
  public int inferenceProblemHashCode(boolean ignoreAnnotations) {
    return ignoreAnnotations
        ? inferenceProblemHashIgnoringAnnotations
        : inferenceProblemHashNotIgnoringAnnotations;
  }

  /**
   * Where an implicitly typed lambda parameter's type comes from: the target type of the lambda
   * that declares it, and the parameter's index in the lambda's parameter list.
   *
   * <p>The lambda's target type is stored rather than the parameter's own type because, when this
   * is recorded, the target type might still contain inference variables.
   *
   * @param lambdaTargetType the target type of the lambda that declares the parameter
   * @param index the index of the parameter in the lambda's parameter list
   */
  public record LambdaParamTarget(AbstractType lambdaTargetType, int index) {}

  /**
   * Maps each implicitly typed lambda parameter encountered by this inference problem to the
   * information needed to compute its type.
   *
   * @see InvocationTypeInference#getLambdaParameterType(VariableElement)
   */
  public final Map<VariableElement, LambdaParamTarget> lambdaParamTargets = new HashMap<>();

  /**
   * The method invocations, class instance creations, and method references that need unchecked
   * conversion.
   *
   * <p>An expression needs unchecked conversion if unchecked conversion was necessary to check one
   * of that expression's own arguments, whether or not the argument is pertinent to applicability.
   * If unchecked conversion was necessary to check an argument of a nested invocation, then the
   * nested invocation needs unchecked conversion, but the enclosing one does not; this matches
   * javac. The invocation type of each expression in this set has an erased return type (JLS
   * 15.12.2.6).
   */
  public final Set<ExpressionTree> needUncheckedConversion = new LinkedHashSet<>();

  /**
   * Records where each parameter of an implicitly typed lambda gets its type from.
   *
   * @param parameters the formal parameters of an implicitly typed lambda
   * @param lambdaTargetType the target type of that lambda
   */
  public void addLambdaParamTargets(
      List<? extends VariableTree> parameters, AbstractType lambdaTargetType) {
    for (int i = 0; i < parameters.size(); i++) {
      VariableElement paramElt = TreeUtils.elementFromDeclaration(parameters.get(i));
      assert paramElt != null : "@AssumeAssertion(nullness): javac attributed the lambda";
      lambdaParamTargets.put(paramElt, new LambdaParamTarget(lambdaTargetType, i));
    }
  }

  /**
   * Creates a context.
   *
   * @param factory type factory
   * @param pathToExpression path to the expression whose type arguments are inferred
   * @param inference inference object
   */
  public Java8InferenceContext(
      AnnotatedTypeFactory factory, TreePath pathToExpression, InvocationTypeInference inference) {
    this(factory, pathToExpression, inference, false);
  }

  /**
   * Creates a context.
   *
   * @param factory type factory
   * @param pathToExpression path to the expression whose type arguments are inferred
   * @param inference inference object
   * @param useLocalVariableDefault whether to apply the local-variable default to the target type;
   *     see {@link #useLocalVariableDefault}
   */
  @SuppressWarnings({
    "this-escape",
    "nullness:argument", // Objects.hash uses only the identity hash code of `this`, and the
    // InferenceFactory constructor reads only `typeFactory`, which is already set.
    "nullness:assignment" // see the justification for "nullness:argument"
  })
  public Java8InferenceContext(
      AnnotatedTypeFactory factory,
      TreePath pathToExpression,
      InvocationTypeInference inference,
      boolean useLocalVariableDefault) {
    this.typeFactory = factory;
    this.useLocalVariableDefault = useLocalVariableDefault;
    this.pathToExpression = pathToExpression;
    this.env = factory.getProcessingEnv();
    this.inference = inference;
    JavacProcessingEnvironment javacEnv = (JavacProcessingEnvironment) env;
    Types javacTypes = Types.instance(javacEnv.getContext());
    this.types = javacTypes;
    this.modelTypes = factory.getProcessingEnv().getTypeUtils();
    ClassTree clazz = TreePathUtil.enclosingClass(pathToExpression);
    this.enclosingType = (DeclaredType) TreeUtils.typeOf(clazz);
    this.maps = new HashMap<>();
    this.error = TypesUtils.typeFromClass(Error.class, env.getTypeUtils(), env.getElementUtils());
    this.runtimeException =
        TypesUtils.typeFromClass(RuntimeException.class, env.getTypeUtils(), env.getElementUtils());
    this.inferenceProblemHashIgnoringAnnotations = Objects.hash(true, this, factory);
    this.inferenceProblemHashNotIgnoringAnnotations = Objects.hash(false, this, factory);
    this.inferenceTypeFactory = new InferenceFactory(this);
    this.object = inferenceTypeFactory.getObject();
    QualifierHierarchy qualifierHierarchy = factory.getQualifierHierarchy();
    this.polymorphicQualifierScanner =
        new SimpleAnnotatedTypeScanner<>(
            (type, p) -> {
              for (AnnotationMirror anno : type.getPrimaryAnnotations()) {
                if (qualifierHierarchy.isPolymorphicQualifier(anno)) {
                  return true;
                }
              }
              return false;
            },
            Boolean::logicalOr,
            false);
    this.polymorphicQualifierReplacer =
        new DoubleAnnotatedTypeScanner<Void>() {
          @Override
          protected Void defaultAction(AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
            if (type1 == null || type2 == null) {
              return null;
            }
            for (AnnotationMirror top : qualifierHierarchy.getTopAnnotations()) {
              AnnotationMirror anno1 = type1.getPrimaryAnnotationInHierarchy(top);
              AnnotationMirror anno2 = type2.getPrimaryAnnotationInHierarchy(top);
              if (anno1 == null || anno2 == null) {
                // A type without a primary annotation in this hierarchy, such as a use of a type
                // variable, has no qualifier here for the other type to conflict with.
                continue;
              }
              if (qualifierHierarchy.isPolymorphicQualifier(anno1)) {
                if (!qualifierHierarchy.isPolymorphicQualifier(anno2)) {
                  type1.replaceAnnotation(anno2);
                }
              } else if (qualifierHierarchy.isPolymorphicQualifier(anno2)) {
                type2.replaceAnnotation(anno1);
              }
            }
            return null;
          }

          /*
           * Pairs each bound of {@code type} with the bound of {@code p} that has the same
           * erasure, as {@link #enclosingTypesAndWildcardBoundsAreMutualSubtypes} does, rather
           * than with the bound at the same index: the order of the bounds does not affect the Java
           * type of an intersection.
           */
          @Override
          public Void visitIntersection(AnnotatedIntersectionType type, AnnotatedTypeMirror p) {
            if (visitedNodes.containsKey(type)) {
              return null;
            }
            visitedNodes.put(type, null);
            List<AnnotatedTypeMirror> bounds2 = ((AnnotatedIntersectionType) p).getBounds();
            for (AnnotatedTypeMirror bound1 : type.getBounds()) {
              AnnotatedTypeMirror bound2 = boundWithSameErasure(bound1, bounds2, javacTypes);
              if (bound2 != null) {
                scan(bound1, bound2);
              }
            }
            return null;
          }
        };
  }

  /**
   * Returns true if {@code type}, or any type that it contains, has a polymorphic primary
   * annotation.
   *
   * @param type an annotated type
   * @return true if {@code type}, or any type that it contains, has a polymorphic primary
   *     annotation
   */
  public boolean hasPolymorphicQualifier(AnnotatedTypeMirror type) {
    return polymorphicQualifierScanner.visit(type);
  }

  /**
   * Returns true if each of {@code type1} and {@code type2} is a subtype of the other. Unlike
   * {@link AnnotatedTypeMirror#equals}, this does not require the underlying Java types to be the
   * same object, so it can compare types made by applying instantiations separately.
   *
   * @param type1 an annotated type
   * @param type2 an annotated type
   * @return true if each of {@code type1} and {@code type2} is a subtype of the other
   */
  public boolean areMutualSubtypes(AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
    TypeHierarchy typeHierarchy = typeFactory.getTypeHierarchy();
    return typeHierarchy.isSubtype(type1, type2) && typeHierarchy.isSubtype(type2, type1);
  }

  /**
   * Returns true if {@link #areMutualSubtypes} holds for {@code type1} and {@code type2}, and also
   * for each pair of corresponding enclosing types within them, ignoring the primary annotations of
   * the enclosing types. The type hierarchy does not compare enclosing types, so {@link
   * #areMutualSubtypes} alone does not notice that {@code Outer<@NonNull String>.Inner} and {@code
   * Outer<@Nullable String>.Inner} differ.
   *
   * <p>This method ignores the primary annotation of an enclosing type because that annotation can
   * come from the flow-sensitive type of a receiver. For example, within a constructor, the
   * enclosing type of {@code new Inner()} is {@code @UnderInitialization Outer}, but the enclosing
   * type of a declared type {@code Inner} is {@code @Initialized Outer}.
   *
   * <p>The bounds of each pair of corresponding wildcards within them, including {@code type1} and
   * {@code type2} themselves, must be mutual subtypes too. The type hierarchy compares two
   * wildcards by their extends bounds, so {@link #areMutualSubtypes} alone does not notice that
   * {@code ? super @NonNull String} and {@code ? super @Nullable String} differ. Nor does it notice
   * that {@code Box<List<? super @NonNull String>>} and {@code Box<List<? super @Nullable String>>}
   * differ: it compares two type arguments that are not wildcards for equality, which compares
   * wildcard type arguments within them by the erasures of their captured upper bounds. The same
   * holds for array component types when the {@code -AinvariantArrays} command-line option is
   * given, as in {@code Box<? extends List<@NonNull String>>[]} and {@code Box<? extends
   * List<@Nullable String>>[]}.
   *
   * <p>Use this method to decide whether two types that should be interchangeable have the same
   * annotations everywhere, rather than to check a constraint.
   *
   * @param type1 an annotated type
   * @param type2 an annotated type
   * @return true if {@code type1} and {@code type2} are mutual subtypes and so are their
   *     corresponding enclosing types, ignoring the primary annotations of the enclosing types, and
   *     the bounds of their corresponding wildcards
   */
  public boolean areMutualSubtypesIncludingEnclosingTypes(
      AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
    return areMutualSubtypes(type1, type2)
        && enclosingTypesAndWildcardBoundsAreMutualSubtypes(type1, type2);
  }

  /**
   * Returns true if each pair of corresponding enclosing types within {@code type1} and {@code
   * type2} are mutual subtypes, ignoring the primary annotations of the enclosing types, as are the
   * bounds of each pair of corresponding wildcards. Unlike {@link
   * #areMutualSubtypesIncludingEnclosingTypes}, this does not compare {@code type1} and {@code
   * type2} themselves, unless they are wildcards.
   *
   * @param type1 an annotated type
   * @param type2 an annotated type
   * @return true if each pair of corresponding enclosing types are mutual subtypes, ignoring the
   *     primary annotations of the enclosing types, as are the bounds of each pair of corresponding
   *     wildcards
   */
  public boolean enclosingTypesAndWildcardBoundsAreMutualSubtypes(
      AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
    return enclosingTypesAndWildcardBoundsAreMutualSubtypes(type1, type2, new IdentityHashMap<>());
  }

  /**
   * Returns true if each pair of corresponding enclosing types within {@code type1} and {@code
   * type2} are mutual subtypes, ignoring the primary annotations of the enclosing types, as are the
   * upper bounds and the lower bounds of each pair of corresponding wildcards. If the type
   * hierarchy ignores the type arguments of raw types, then so does this method. Positions
   * correspond only where the two types have the same structure; elsewhere, nothing is compared. In
   * particular, nothing within two declared types of different classes is compared, because their
   * type arguments need not correspond by index, as for {@code Swap<X, Y> extends Pair<Y, X>}.
   * Nothing within the type arguments of {@code java.lang.Class} is compared either, because the
   * type hierarchy ignores their qualifiers. The positions visited are type arguments, array
   * component types, wildcard bounds, and intersection bounds. A bound of one intersection type
   * corresponds to the bound of the other that has the same erasure, wherever it appears in the
   * list of bounds. The bounds of type variables, including captured type variables, are not
   * visited.
   *
   * @param type1 an annotated type
   * @param type2 an annotated type
   * @param visitedWildcards maps each wildcard of {@code type1} that this comparison has visited to
   *     the wildcards of {@code type2} that it has been compared against. The type argument of a
   *     raw type can be a wildcard that is reachable from its own bound, so stopping at a pair of
   *     wildcards that has already been visited ensures termination. Pairs stay recorded for the
   *     whole comparison, not just the current recursion path, so that mutually bounded type
   *     parameters of a raw type do not cause exponential work; this is sound because any {@code
   *     false} result ends the whole comparison. A wildcard of {@code type1} is still compared
   *     against each distinct wildcard of {@code type2}.
   * @return true if each pair of corresponding enclosing types are mutual subtypes, ignoring the
   *     primary annotations of the enclosing types, as are the bounds of each pair of corresponding
   *     wildcards
   */
  private boolean enclosingTypesAndWildcardBoundsAreMutualSubtypes(
      AnnotatedTypeMirror type1,
      AnnotatedTypeMirror type2,
      IdentityHashMap<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards) {
    if (type1.getKind() != type2.getKind()) {
      return true;
    }
    switch (type1.getKind()) {
      case DECLARED -> {
        AnnotatedDeclaredType dt1 = (AnnotatedDeclaredType) type1;
        AnnotatedDeclaredType dt2 = (AnnotatedDeclaredType) type2;
        if (!dt1.getUnderlyingType().asElement().equals(dt2.getUnderlyingType().asElement())) {
          return true;
        }
        AnnotatedDeclaredType enclosing1 = dt1.getEnclosingType();
        AnnotatedDeclaredType enclosing2 = dt2.getEnclosingType();
        // Enclosing types are compared as for interchangeability, including the bounds of their
        // wildcards:  areMutualSubtypes compares wildcards within a type argument that is not a
        // wildcard by the erasures of their captured upper bounds only, so it does not notice
        // that `Outer<Box<? super @NonNull String>[]>` and `Outer<Box<? super @Nullable String>[]>`
        // differ.
        if (enclosing1 != null
            && enclosing2 != null
            && !(areMutualSubtypesIgnoringPrimaryAnnotations(enclosing1, enclosing2)
                && enclosingTypesAndWildcardBoundsAreMutualSubtypes(
                    enclosing1, enclosing2, visitedWildcards))) {
          return false;
        }
        if (TypesUtils.isClass(dt1.getUnderlyingType())) {
          // The qualifiers in the type arguments of java.lang.Class never matter, as in
          // DefaultTypeHierarchy#visitTypeArgs, so neither do those of enclosing types within them.
          return true;
        }
        List<AnnotatedTypeMirror> args1 = dt1.getTypeArguments();
        List<AnnotatedTypeMirror> args2 = dt2.getTypeArguments();
        if (args1.size() != args2.size()) {
          return true;
        }
        for (int i = 0; i < args1.size(); i++) {
          if (!enclosingTypesAndWildcardBoundsAreMutualSubtypes(
              args1.get(i), args2.get(i), visitedWildcards)) {
            return false;
          }
        }
        return true;
      }
      case ARRAY -> {
        return enclosingTypesAndWildcardBoundsAreMutualSubtypes(
            ((AnnotatedArrayType) type1).getComponentType(),
            ((AnnotatedArrayType) type2).getComponentType(),
            visitedWildcards);
      }
      case WILDCARD -> {
        AnnotatedWildcardType wt1 = (AnnotatedWildcardType) type1;
        AnnotatedWildcardType wt2 = (AnnotatedWildcardType) type2;
        if (typeFactory.ignoreRawTypeArguments
            && (wt1.isTypeArgOfRawType() || wt2.isTypeArgOfRawType())) {
          // The type hierarchy ignores the type arguments of raw types, as in
          // StructuralEqualityComparer#visitWildcard_Wildcard.
          return true;
        }
        Set<AnnotatedTypeMirror> visitedWith =
            visitedWildcards.computeIfAbsent(
                type1, k -> Collections.newSetFromMap(new IdentityHashMap<>()));
        if (!visitedWith.add(type2)) {
          // This pair is either on the current recursion path or has already been compared and
          // found to be mutual subtypes: any `false` ends the whole comparison.
          return true;
        }
        // The type hierarchy compares two wildcards by their extends bounds only, and when it
        // compares them for equality, as within a type argument that is not a wildcard, only by the
        // erasures of their captured extends bounds.
        if (!(areMutualSubtypes(wt1.getExtendsBound(), wt2.getExtendsBound())
            && areMutualSubtypes(wt1.getSuperBound(), wt2.getSuperBound()))) {
          return false;
        }
        return enclosingTypesAndWildcardBoundsAreMutualSubtypes(
                wt1.getExtendsBound(), wt2.getExtendsBound(), visitedWildcards)
            && enclosingTypesAndWildcardBoundsAreMutualSubtypes(
                wt1.getSuperBound(), wt2.getSuperBound(), visitedWildcards);
      }
      case INTERSECTION -> {
        List<AnnotatedTypeMirror> bounds1 = ((AnnotatedIntersectionType) type1).getBounds();
        List<AnnotatedTypeMirror> bounds2 = ((AnnotatedIntersectionType) type2).getBounds();
        for (AnnotatedTypeMirror bound1 : bounds1) {
          // The order of the bounds does not affect the Java type of an intersection, so each
          // bound is paired with the bound of the other intersection that has the same erasure,
          // rather than with the one at the same index.  No two bounds of an intersection have the
          // same erasure, so that bound, if any, is unique.
          AnnotatedTypeMirror bound2 = boundWithSameErasure(bound1, bounds2, types);
          // A bound of an intersection is not an enclosing type, but it can contain one.  The
          // bounds themselves are compared by areMutualSubtypes, where needed.
          if (bound2 != null
              && !enclosingTypesAndWildcardBoundsAreMutualSubtypes(
                  bound1, bound2, visitedWildcards)) {
            return false;
          }
        }
        return true;
      }
      default -> {
        return true;
      }
    }
  }

  /**
   * Returns true if {@link #areMutualSubtypes} would hold for {@code type1} and {@code type2} if
   * they had the same primary annotations.
   *
   * @param type1 a declared type
   * @param type2 a declared type
   * @return true if {@code type1} and {@code type2} are mutual subtypes, ignoring their primary
   *     annotations
   */
  private boolean areMutualSubtypesIgnoringPrimaryAnnotations(
      AnnotatedDeclaredType type1, AnnotatedDeclaredType type2) {
    AnnotatedDeclaredType type2WithPrimaries1 = type2.shallowCopy();
    type2WithPrimaries1.replaceAnnotations(type1.getPrimaryAnnotations());
    return areMutualSubtypes(type1, type2WithPrimaries1);
  }

  /**
   * Returns the element of {@code bounds} whose erasure is the same as that of {@code bound}, or
   * null if there is none.
   *
   * @param bound a bound of an intersection type
   * @param bounds the bounds of another intersection type
   * @param types the javac type utilities
   * @return the element of {@code bounds} whose erasure is the same as that of {@code bound}, or
   *     null
   */
  private static @Nullable AnnotatedTypeMirror boundWithSameErasure(
      AnnotatedTypeMirror bound, List<AnnotatedTypeMirror> bounds, Types types) {
    Type erasure = types.erasure((Type) bound.getUnderlyingType());
    for (AnnotatedTypeMirror candidate : bounds) {
      if (types.isSameType(erasure, types.erasure((Type) candidate.getUnderlyingType()))) {
        return candidate;
      }
    }
    return null;
  }

  /**
   * Returns copies of {@code type1} and {@code type2} in which each polymorphic primary annotation
   * has been replaced by the annotation at the same position and in the same qualifier hierarchy in
   * the other type. A comparison of the copies therefore succeeds wherever a polymorphic qualifier
   * is compared -- a polymorphic qualifier could be instantiated to whatever it is compared against
   * -- and is unchanged everywhere else.
   *
   * <p>The two types must have the same structure, which holds when their underlying Java types are
   * the same.
   *
   * @param type1 a type
   * @param type2 a type with the same structure as {@code type1}
   * @return copies of the two types, in the order the arguments were given
   */
  public ReplacedTypes replacePolymorphicQualifiers(
      AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
    AnnotatedTypeMirror copy1 = type1.deepCopy();
    AnnotatedTypeMirror copy2 = type2.deepCopy();
    polymorphicQualifierReplacer.visit(copy1, copy2);
    return new ReplacedTypes(copy1, copy2);
  }

  /**
   * A pair of annotated types computed from two input types, such as by {@link
   * #replacePolymorphicQualifiers}. Each element is a modified copy of the corresponding input or,
   * if the method that returns the pair did not need to modify that input, the input itself. A
   * caller does not know which, so it must not mutate either element.
   *
   * @param type1 the first input, or a modified copy of it
   * @param type2 the second input, or a modified copy of it
   */
  public record ReplacedTypes(AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {}

  /**
   * Returns the path to the expression whose type arguments are inferred.
   *
   * @return the path to the expression whose type arguments are inferred
   */
  public TreePath getPathToExpression() {
    return pathToExpression;
  }

  /**
   * Sets the path to the expression whose type arguments are inferred.
   *
   * <p>This method exists because inference for an outer invocation does not always instantiate the
   * type variables of a method reference that appears within one of its arguments. (The method
   * reference need not be the argument itself; it might be nested, as {@code A::m} is in {@code
   * foo(flag ? A::m : B::m)}.) In that case, inference is run a second time, on the method
   * reference itself, in this same context: the variables and maps that the first run created are
   * still needed, but the target type (see {@link
   * org.checkerframework.framework.util.typeinference8.types.InferenceFactory#getTargetType}) must
   * now be computed with respect to the method reference rather than the outer invocation. Calling
   * this method is what makes that happen, so its effect depends on when it is called relative to
   * the two inference runs.
   *
   * @param pathToExpression the path to the expression whose type arguments are inferred
   */
  public void setPathToExpression(TreePath pathToExpression) {
    this.pathToExpression = pathToExpression;
  }

  /**
   * Returns the next number to use as the id for a non-capture variable. This id is only unique for
   * this inference problem.
   *
   * @return the next number to use as the id for a non-capture variable
   */
  public int getNextVariableId() {
    return variableCount++;
  }

  /**
   * Returns the next number to use as the id for a capture variable. This id is only unique for
   * this inference problem.
   *
   * @return the next number to use as the id for a capture variable
   */
  public int getNextCaptureVariableId() {
    return captureVariableCount++;
  }

  /**
   * Returns the next number to use as the id for a qualifier variable. This id is only unique for
   * this inference problem.
   *
   * @return the next number to use as the id for a qualifier variable
   */
  public int getNextQualifierVariableId() {
    return qualifierVarCount++;
  }
}
