package org.checkerframework.framework.util.typeinference8.types;

import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Type.WildcardType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.AnnotatedTypeParameterBounds;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.SameTypeAtmComparer;
import org.checkerframework.framework.type.TypeHierarchy;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.typeinference8.constraint.Constraint;
import org.checkerframework.framework.util.typeinference8.constraint.ConstraintSet;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext.ReplacedTypes;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TypesUtils;

/**
 * This class represents "types" that "include type-like syntax that contains inference variables"
 * (see <a href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.1.1">JLS
 * section 18.1.1</a>). Three subclasses of this class are:
 *
 * <ul>
 *   <li>{@link ProperType}: types that do not contain inference variables
 *   <li>{@link Variable}: inference variables
 *   <li>{@link InferenceType}: type-like syntax that contains at least one inference variable
 * </ul>
 */
public abstract class AbstractType {

  /** The kind of {@link AbstractType}. */
  public enum Kind {
    /** {@link ProperType}, a type that contains no inference variables. */
    PROPER,
    /** {@link UseOfVariable}, a use of an inference variable. */
    USE_OF_VARIABLE,
    /**
     * {@link InferenceType}, a type that contains inference variables, but is not an inference
     * variable.
     */
    INFERENCE_TYPE
  }

  /** The context object. */
  protected final Java8InferenceContext context;

  /** The {@link AnnotatedTypeFactory}. */
  protected final AnnotatedTypeFactory typeFactory;

  /**
   * True if the primary annotations of this type should be ignored during inference, because they
   * do not constrain any inference variable's annotations. For a type variable or a wildcard, the
   * primary annotations of its bounds are also ignored. It does not include annotations nested in
   * this type, such as those of its type arguments or its component type.
   *
   * <p>For example, this field is true for a bound that {@link UseOfVariable#addBound} creates from
   * a use of an inference variable that has a primary annotation, such as {@code @Nullable T}. That
   * annotation overrides {@code T}'s, so the constraint {@code @Nullable T <: @Nullable String}
   * relates only the Java types of {@code T} and {@code String}. This field is also true for a type
   * derived from such a bound.
   *
   * <p>A proper {@code EQUAL} bound whose field is true, such as {@code T = @NonNull U} from the
   * constraint {@code @NonNull T = @NonNull U}, can become a variable's instantiation. It then
   * gives only the variable's Java type; its annotations come from the variable's other bounds (see
   * {@link
   * org.checkerframework.framework.util.typeinference8.util.Resolution#resolveIgnoredAnnotations}).
   * A position where applying instantiations put such an instantiation is an ignored position; see
   * {@link ProperType#getOrigin}.
   *
   * <p>This field applies to every qualifier hierarchy at once, even when it was set because of a
   * primary annotation that appears in only some of the hierarchies. TODO: Make this per-hierarchy,
   * so that the hierarchies without such a primary annotation are still compared.
   */
  public final boolean ignoreAnnotations;

  /**
   * Creates an {@link AbstractType}.
   *
   * @param context the context object
   * @param ignoreAnnotations true if the annotations on this type should be ignored
   */
  protected AbstractType(Java8InferenceContext context, boolean ignoreAnnotations) {
    this.context = context;
    this.typeFactory = context.typeFactory;
    this.ignoreAnnotations = ignoreAnnotations;
  }

  /**
   * Returns the kind of {@link AbstractType}.
   *
   * @return the kind of {@link AbstractType}
   */
  public abstract Kind getKind();

  /**
   * Returns true if this type is a proper type.
   *
   * @return true if this type is a proper type
   */
  public boolean isProper() {
    return getKind() == Kind.PROPER;
  }

  /**
   * Returns true if this type is a use of an inference variable.
   *
   * @return true if this type is a use of an inference variable
   */
  public boolean isUseOfVariable() {
    return getKind() == Kind.USE_OF_VARIABLE;
  }

  /**
   * Returns true if this type contains inference variables, but is not an inference variable.
   *
   * @return true if this type contains inference variables, but is not an inference variable
   */
  public boolean isInferenceType() {
    return getKind() == Kind.INFERENCE_TYPE;
  }

  /**
   * Returns the TypeKind of the underlying Java type.
   *
   * @return the TypeKind of the underlying Java type
   */
  public final TypeKind getTypeKind() {
    return getJavaType().getKind();
  }

  /**
   * Creates a type using the given types.
   *
   * @param atm annotated type mirror
   * @param ignoreAnnotations true if the annotations on this type should be ignored
   * @return the new type
   */
  public abstract AbstractType create(AnnotatedTypeMirror atm, boolean ignoreAnnotations);

  /**
   * Creates types using the given types.
   *
   * @param atms annotated type mirrors
   * @param ignoreAnnotations true if the annotations on this type should be ignored
   * @return the new types
   */
  public final List<AbstractType> create(
      Collection<? extends AnnotatedTypeMirror> atms, boolean ignoreAnnotations) {
    List<AbstractType> list = new ArrayList<>(atms.size());
    for (AnnotatedTypeMirror atm : atms) {
      list.add(create(atm, ignoreAnnotations));
    }
    return list;
  }

  /**
   * Returns the underlying Java type without inference variables.
   *
   * @return the underlying Java type without inference variables
   */
  public abstract TypeMirror getJavaType();

  /**
   * Returns the underlying annotated type.
   *
   * @return the underlying annotated type
   */
  public abstract AnnotatedTypeMirror getAnnotatedType();

  /**
   * Returns a collection of all inference variables referenced by this type.
   *
   * @return a collection of all inference variables referenced by this type
   */
  public abstract Collection<Variable> getInferenceVariables();

  /**
   * Returns this type with each use of an inference variable that has an instantiation replaced by
   * that instantiation (see {@link Variable#getInstantiation}). The result may be this type itself.
   *
   * @return this type with the instantiations of its inference variables applied
   */
  public abstract AbstractType applyInstantiations();

  /**
   * Returns the type that this type was made from by applying instantiations, if this is a proper
   * type made that way and at least one of those instantiations ignores annotations; otherwise,
   * null. See {@link ProperType#getOrigin}.
   *
   * @return the type that this type was made from, or null
   */
  public @Nullable InferenceType getOrigin() {
    return null;
  }

  /**
   * Returns the inference variables that the origin of this type contains (see {@link #getOrigin}),
   * or the empty collection if this type has no origin. Unlike {@link #getInferenceVariables},
   * which is empty for a proper type, this reports the variables whose instantiations determine the
   * ignored positions of a proper type (see {@link IgnoredAnnotations}).
   *
   * @return the inference variables that the origin of this type contains
   */
  public Collection<Variable> getOriginInferenceVariables() {
    return Collections.emptyList();
  }

  /**
   * Returns true if this type is java.lang.Object.
   *
   * @return true if this type is java.lang.Object
   */
  public abstract boolean isObject();

  /**
   * Assuming the type is a declared type, this method returns the upper bounds of its type
   * parameters. (A type parameter of a declared type can't refer to any type being inferred, so the
   * bounds are proper types.)
   *
   * <p>This implementation always returns a list. The return type is {@code @Nullable} only because
   * {@link UseOfVariable#getTypeParameterBounds()} returns null.
   *
   * @return the upper bounds of the type parameters of this type
   */
  public @Nullable List<ProperType> getTypeParameterBounds() {
    TypeElement typeelem = (TypeElement) ((DeclaredType) getJavaType()).asElement();
    List<ProperType> bounds = new ArrayList<>();
    List<AnnotatedTypeParameterBounds> typeVars =
        typeFactory.typeVariablesFromUse((AnnotatedDeclaredType) getAnnotatedType(), typeelem);
    for (AnnotatedTypeParameterBounds bound : typeVars) {
      bounds.add(new ProperType(bound.getUpperBound(), context, false));
    }
    return bounds;
  }

  /**
   * Returns a new type that is the capture of this type.
   *
   * @param context the context object
   * @return a new type that is the capture of this type
   */
  public AbstractType capture(Java8InferenceContext context) {
    AnnotatedTypeMirror capturedType =
        context.typeFactory.applyCaptureConversion(getAnnotatedType());
    return create(capturedType, ignoreAnnotations);
  }

  /**
   * If {@code superType} is a supertype of this type, then this method returns the supertype of
   * this type that is the same class as {@code superType}. Otherwise, it returns null.
   *
   * @param superType a type; need not be a supertype of this type
   * @return supertype of this type that is the same class as {@code superType}, or null if one
   *     doesn't exist
   */
  public @Nullable AbstractType asSuper(TypeMirror superType) {
    TypeMirror typeJava = getJavaType();
    if (typeJava.getKind() == TypeKind.WILDCARD) {
      typeJava = ((WildcardType) typeJava).getExtendsBound();
    }
    TypeMirror asSuperJava = context.types.asSuper((Type) typeJava, ((Type) superType).asElement());
    if (asSuperJava == null) {
      return null;
    }

    AnnotatedTypeMirror type = getAnnotatedType();

    if (type.getKind() == TypeKind.WILDCARD) {
      type = ((AnnotatedWildcardType) type).getExtendsBound();
    }

    AnnotatedTypeMirror superAnnotatedType =
        AnnotatedTypeMirror.createType(superType, typeFactory, type.isDeclaration());
    typeFactory.initializeAtm(superAnnotatedType);
    AnnotatedTypeMirror asSuper = AnnotatedTypes.asSuper(typeFactory, type, superAnnotatedType);
    return create(asSuper, ignoreAnnotations);
  }

  /**
   * Returns the supertype of this type that is the class of the parameterized type {@code
   * superType}, viewed through a bound of this type's intersection upper bound whose view is
   * consistent with the current bounds of the inference variables that are type arguments of {@code
   * superType}. Among such bounds, one whose view also agrees with the proper type arguments of
   * {@code superType} is preferred; otherwise, the first such bound is used. Returns null if this
   * type is not a proper type whose upper bound (see {@link
   * IgnoredAnnotations#upperBoundIfTypeVariable}) is an intersection type, or if no such bound
   * exists.
   *
   * <p>A bound's view is consistent with the bounds of the inference variables if, for each type
   * argument of {@code superType} that is a use of an inference variable, the view's corresponding
   * type argument, if it is a proper type, is compatible with that variable's current proper
   * bounds, and likewise for each such use nested in a type argument, such as the use of B in
   * {@code Pair<B, @Nullable String>}, in the bound of a wildcard, such as {@code ? extends B}, or
   * in an enclosing type, such as {@code Outer<B>.Inner}; see {@link
   * #isConsistentWithVariableBounds}. If the use has a primary annotation, then the primary
   * annotations of the view's type argument are ignored, but not the annotations nested in it, such
   * as those of its own type arguments. The reduction of the constraint makes that type argument an
   * equal, lower, or upper bound of the variable, so a view that is not consistent would make
   * inference fail. For the same reason, if {@code superType} uses a variable more than once, as in
   * {@code IHolder2<B, B>}, then the bounds that the view gives that variable must also be
   * compatible with one another.
   *
   * <p>A bound's view agrees with {@code superType} if the type hierarchy accepts the view as a
   * subtype of {@code superType} with each type argument, at any depth, that is not a proper type
   * replaced by the view's corresponding type argument (see {@link #replaceInferencePositions}).
   * The fixed qualifiers within a type argument that contains an inference variable, such as the
   * {@code @Nullable String} of {@code Pair<B, @Nullable String>}, are kept, so they can
   * distinguish the bounds. The type hierarchy ignores enclosing types, so agreement also requires
   * that corresponding enclosing types be related as the types that they enclose are; see {@link
   * IgnoredAnnotations#enclosingTypesAreSubtypes}. For example, only a view whose type argument has
   * the enclosing type {@code Outer<@NonNull String>} agrees with the type argument {@code
   * Outer<@NonNull String>.Inner<B>}, but such a view also agrees with the type argument {@code ?
   * extends Outer<? extends @Nullable Object>.Inner<B>}.
   *
   * <p>For example, if this type is {@code H extends NonNullIHolder2<U> & NullableIHolder2<U>},
   * where {@code NonNullIHolder2<U>} extends {@code IHolder2<@NonNull U, @NonNull String>} and
   * {@code NullableIHolder2<U>} extends {@code IHolder2<@Nullable U, @Nullable String>}, {@code
   * superType} is {@code IHolder2<B, @Nullable String>} for an inference variable B, and B has the
   * lower bound {@code @Nullable U}, then the result is {@code IHolder2<@Nullable U, @Nullable
   * String>}, from the second bound. If the first bound instead extended {@code IHolder2<@Nullable
   * U, @NonNull String>} and the second extended {@code IHolder2<@NonNull U, @Nullable String>},
   * then the result would come from the first bound: the second bound's view agrees with {@code
   * superType}, but it is not consistent with the lower bound of B.
   *
   * <p>{@link #asSuper(TypeMirror)} views an intersection type through its first bound of a
   * subclass of the class of {@code superType}, as javac does. Every such bound gives the same Java
   * type, but the bounds can differ in their annotations, and the type hierarchy accepts the
   * intersection type as a subtype of {@code superType} if some bound is one.
   *
   * <p>This is a heuristic: it takes into account only the bounds that the inference variables have
   * when the constraint is reduced, not bounds that later constraints add. To make those bounds
   * available, a subtyping constraint for which {@link #hasDifferingIntersectionViews} is true is
   * reduced after the other constraints in its constraint set.
   *
   * <p>TODO: If several bounds' views agree with {@code superType}, then this returns the first
   * one, although the views can differ at a type argument that is not a proper type. The caller
   * reduces the constraint using that view alone, so its type argument there becomes a bound of the
   * inference variable, and a later constraint that only another agreeing view satisfies makes
   * inference fail. Fixing this requires keeping every agreeing view until the other constraints on
   * the inference variables are known, which the constraint reduction of JLS 18.2 has no way to
   * express.
   *
   * <p>TODO: If more than one constraint is deferred, then the choice for the one that is reduced
   * first does not take into account the bounds that the others add. So the result can depend on
   * the order of the constraints, and inference can fail even though some combination of choices
   * would succeed. For example, suppose that the views of {@code H} are {@code IHolder2<@NonNull
   * U, @NonNull U>} and {@code IHolder2<@Nullable U, @Nullable U>}, and those of {@code K} are
   * {@code IHolder2<@Nullable U, @Nullable U>} and {@code IHolder2<@NonNull U, @Nullable U>}. If
   * {@code H <: IHolder2<B, C>} is reduced before {@code K <: IHolder2<B, C>}, then the first view
   * of {@code H} is chosen, and neither view of {@code K} is consistent with it. Fixing this
   * requires considering the views of all the deferred constraints together.
   *
   * @param superType a parameterized declared type, which need not be a proper type
   * @return the supertype of this type that is the class of {@code superType}, viewed through a
   *     bound whose view is consistent with the current bounds of the inference variables in {@code
   *     superType}, preferring one whose view agrees with the proper type arguments of {@code
   *     superType}; or null
   */
  public @Nullable AbstractType asSuperThroughAgreeingBound(AbstractType superType) {
    if (!isProper()) {
      return null;
    }
    AbstractType upperBound = IgnoredAnnotations.upperBoundIfTypeVariable(this);
    List<AbstractType> superTypeArgs = superType.getTypeArguments();
    if (upperBound.getTypeKind() != TypeKind.INTERSECTION || superTypeArgs == null) {
      return null;
    }
    AnnotatedDeclaredType superATM = (AnnotatedDeclaredType) superType.getAnnotatedType();
    TypeHierarchy typeHierarchy = typeFactory.getTypeHierarchy();
    AbstractType firstConsistentView = null;
    for (AbstractType bound : upperBound.getIntersectionBounds()) {
      AbstractType view = bound.asSuper(superType.getJavaType());
      List<AbstractType> viewTypeArgs = view == null ? null : view.getTypeArguments();
      if (view == null
          || view.isRaw()
          || viewTypeArgs == null
          || viewTypeArgs.size() != superTypeArgs.size()
          || !typeArgumentsAreConsistentWithVariableBounds(
              view, superType, Constraint.Kind.SUBTYPE, new ArrayList<>())) {
        continue;
      }
      if (firstConsistentView == null) {
        firstConsistentView = view;
      }
      AnnotatedDeclaredType properSuperATM = superATM.deepCopy();
      List<AnnotatedTypeMirror> args = new ArrayList<>(properSuperATM.getTypeArguments());
      for (int i = 0; i < args.size(); i++) {
        if (!superTypeArgs.get(i).isProper()) {
          args.set(i, replaceInferencePositions(superTypeArgs.get(i), viewTypeArgs.get(i)));
        }
      }
      properSuperATM.setTypeArguments(args);
      if (typeHierarchy.isSubtype(view.getAnnotatedType(), properSuperATM)
          && IgnoredAnnotations.enclosingTypesAreSubtypes(
              view.getAnnotatedType(), properSuperATM, context)) {
        return view;
      }
    }
    return firstConsistentView;
  }

  /**
   * Returns {@code superArg} with each of its type arguments, at any depth, that contains an
   * inference variable replaced by the corresponding type argument of {@code viewArg}, so that the
   * fixed qualifiers of {@code superArg} are kept. For example, if {@code superArg} is {@code
   * Pair<B, @Nullable String>} for an inference variable B and {@code viewArg} is {@code
   * Pair<@NonNull U, @NonNull String>}, then the result is {@code Pair<@NonNull U, @Nullable
   * String>}.
   *
   * <p>If both are inner class types, the enclosing type of the result is computed in the same way
   * from their enclosing types: for example, if {@code superArg} is {@code Outer<@NonNull
   * String>.Inner<B>}, then the enclosing type of the result is {@code Outer<@NonNull String>},
   * whatever that of {@code viewArg} is. The primary annotations of the result are those of {@code
   * superArg}, which are fixed, in each hierarchy in which {@code superArg} has one, and otherwise
   * those of {@code viewArg}: for example, if {@code superArg} is {@code @Nullable
   * Pair<B, @Nullable String>} and {@code viewArg} is {@code @NonNull Pair<@NonNull U, @NonNull
   * String>}, then the result is {@code @Nullable Pair<@NonNull U, @Nullable String>}. If {@code
   * superArg} is a proper type, the result is {@code superArg}'s annotated type. If both are array
   * types, the component type of the result is computed in the same way from their component types:
   * for example, if {@code superArg} is {@code Pair<B, @Nullable String>[]} and {@code viewArg} is
   * {@code Pair<@NonNull U, @NonNull String>[]}, then the result is {@code Pair<@NonNull
   * U, @Nullable String>[]}. If {@code superArg} is a wildcard, the result is usually a wildcard
   * whose bound is computed in the same way; see {@link #replaceInferencePositionsInWildcard}.
   * If {@code superArg} is a use of an inference variable, the result is {@code viewArg}'s
   * annotated type with the fixed primary annotations of the use; see {@link
   * #replaceUseOfVariable}. Otherwise, if {@code superArg} is not a declared type with the same
   * class and the same number of type arguments as {@code viewArg}, then the result is {@code
   * viewArg}'s annotated type.
   *
   * @param superArg a type argument of a parameterized type, which need not be a proper type
   * @param viewArg the corresponding type argument of a view of a type as the class of that
   *     parameterized type
   * @return {@code superArg} with the positions that contain inference variables replaced by those
   *     of {@code viewArg}
   */
  private static AnnotatedTypeMirror replaceInferencePositions(
      AbstractType superArg, AbstractType viewArg) {
    if (superArg.isProper()) {
      return superArg.getAnnotatedType();
    }
    if (superArg.getTypeKind() == TypeKind.DECLARED
        && viewArg.getTypeKind() == TypeKind.DECLARED
        && !superArg.isRaw()
        && !viewArg.isRaw()
        && ((DeclaredType) superArg.getJavaType())
            .asElement()
            .equals(((DeclaredType) viewArg.getJavaType()).asElement())) {
      List<AbstractType> superArgArgs = superArg.getTypeArguments();
      List<AbstractType> viewArgArgs = viewArg.getTypeArguments();
      if (superArgArgs != null
          && viewArgArgs != null
          && superArgArgs.size() == viewArgArgs.size()) {
        AnnotatedDeclaredType result =
            (AnnotatedDeclaredType) viewArg.getAnnotatedType().deepCopy();
        List<AnnotatedTypeMirror> args = new ArrayList<>(superArgArgs.size());
        for (int i = 0; i < superArgArgs.size(); i++) {
          args.add(replaceInferencePositions(superArgArgs.get(i), viewArgArgs.get(i)));
        }
        result.setTypeArguments(args);
        // getTypeArguments() omits the type arguments of the enclosing type.
        AbstractType superEnclosing = superArg.getEnclosingType();
        AbstractType viewEnclosing = viewArg.getEnclosingType();
        if (superEnclosing != null && viewEnclosing != null) {
          result.setEnclosingType(
              (AnnotatedDeclaredType) replaceInferencePositions(superEnclosing, viewEnclosing));
        }
        result.replaceAnnotations(superArg.getAnnotatedType().getPrimaryAnnotations());
        return result;
      }
    }
    if (superArg.getTypeKind() == TypeKind.ARRAY && viewArg.getTypeKind() == TypeKind.ARRAY) {
      AbstractType superComponent = superArg.getComponentType();
      AbstractType viewComponent = viewArg.getComponentType();
      if (superComponent != null && viewComponent != null) {
        AnnotatedArrayType result = (AnnotatedArrayType) viewArg.getAnnotatedType().deepCopy();
        result.setComponentType(replaceInferencePositions(superComponent, viewComponent));
        result.replaceAnnotations(superArg.getAnnotatedType().getPrimaryAnnotations());
        return result;
      }
    }
    if (superArg.getTypeKind() == TypeKind.WILDCARD) {
      return replaceInferencePositionsInWildcard(superArg, viewArg);
    }
    if (superArg.isUseOfVariable()) {
      return replaceUseOfVariable(superArg, viewArg);
    }
    return viewArg.getAnnotatedType();
  }

  /**
   * Returns the annotated type of {@code viewPart}, except that each fixed primary annotation of
   * {@code use} replaces the annotation in the same hierarchy. For example, if {@code use} is
   * {@code @NonNull B} for an inference variable B and {@code viewPart} is {@code @Nullable
   * String}, then the result is {@code @NonNull String}. This is the type that {@code use} has if B
   * is instantiated to {@code viewPart}; see {@link UseOfVariable#applyInstantiations}.
   *
   * @param use a use of an inference variable
   * @param viewPart the part of a view that corresponds to {@code use}
   * @return the annotated type of {@code viewPart}, with the fixed primary annotations of {@code
   *     use}
   */
  private static AnnotatedTypeMirror replaceUseOfVariable(AbstractType use, AbstractType viewPart) {
    AnnotationMirrorSet fixedAnnos = fixedPrimaryAnnotations(use);
    if (fixedAnnos.isEmpty()) {
      return viewPart.getAnnotatedType();
    }
    AnnotatedTypeMirror result = viewPart.getAnnotatedType().deepCopy();
    result.replaceAnnotations(fixedAnnos);
    return result;
  }

  /**
   * Returns the primary annotations of {@code type} that are not polymorphic qualifiers. Inference
   * solves for a polymorphic qualifier (see {@link QualifierVar}), so it is not fixed.
   *
   * @param type a type
   * @return the primary annotations of {@code type} that are not polymorphic qualifiers
   */
  private static AnnotationMirrorSet fixedPrimaryAnnotations(AbstractType type) {
    QualifierHierarchy qh = type.typeFactory.getQualifierHierarchy();
    AnnotationMirrorSet result = new AnnotationMirrorSet();
    result.addAll(type.getAnnotatedType().getPrimaryAnnotations());
    result.removeIf(qh::isPolymorphicQualifier);
    return result;
  }

  /**
   * Implements {@link #replaceInferencePositions} for a wildcard. Returns {@code superArg} with its
   * bound's inference positions replaced by those of {@code viewArg}, or by those of the
   * corresponding bound of {@code viewArg} if {@code viewArg} is a wildcard. For example, if {@code
   * superArg} is {@code ? extends Pair<B, @Nullable String>} for an inference variable B and {@code
   * viewArg} is {@code Pair<@NonNull U, @NonNull String>}, then the result is {@code ? extends
   * Pair<@NonNull U, @Nullable String>}.
   *
   * <p>The bound of {@code superArg} and {@code viewArg} can be of different classes: {@code ?
   * extends Pair<B, C>} can contain a subclass of {@code Pair}, and {@code ? super Pair<B, C>} can
   * contain a superclass of {@code Pair}. So this method first views the subtype as the class of
   * the supertype, as the reduction of the containment constraint does. The same holds for the
   * component types of arrays, such as in {@code ? extends Pair<B, C>[]}; see {@link
   * #replaceInferencePositionsInBound}.
   *
   * <p>If the bound of {@code superArg} is a use of an inference variable that has no fixed primary
   * annotation, or if {@code viewArg} has no corresponding bound, then the result is {@code
   * viewArg}'s annotated type. If the use has a fixed primary annotation, as in {@code ?
   * extends @NonNull B}, then the result is a wildcard whose bound has that annotation.
   *
   * @param superArg a wildcard type argument of a parameterized type, which is not a proper type
   * @param viewArg the corresponding type argument of a view of a type as the class of that
   *     parameterized type
   * @return {@code superArg} with the positions in its bound that contain inference variables
   *     replaced by those of {@code viewArg}
   */
  private static AnnotatedTypeMirror replaceInferencePositionsInWildcard(
      AbstractType superArg, AbstractType viewArg) {
    boolean isLowerBounded = superArg.isLowerBoundedWildcard();
    AbstractType superBound =
        isLowerBounded ? superArg.getWildcardLowerBound() : superArg.getWildcardUpperBound();
    AbstractType viewBound;
    if (viewArg.getTypeKind() != TypeKind.WILDCARD) {
      viewBound = viewArg;
    } else if (viewArg.isLowerBoundedWildcard() != isLowerBounded) {
      return viewArg.getAnnotatedType();
    } else {
      viewBound =
          isLowerBounded ? viewArg.getWildcardLowerBound() : viewArg.getWildcardUpperBound();
    }
    if (superBound.isUseOfVariable() && fixedPrimaryAnnotations(superBound).isEmpty()) {
      return viewArg.getAnnotatedType();
    }

    AnnotatedTypeMirror newBound =
        replaceInferencePositionsInBound(superBound, viewBound, isLowerBounded);
    if (newBound == null) {
      return viewArg.getAnnotatedType();
    }

    AnnotatedWildcardType result = (AnnotatedWildcardType) superArg.getAnnotatedType().deepCopy();
    // Copy the bound, because setting a wildcard's bound can change the bound's annotations.
    newBound = newBound.deepCopy();
    if (isLowerBounded) {
      result.setSuperBound(newBound);
    } else {
      result.setExtendsBound(newBound);
    }
    return result;
  }

  /**
   * Implements {@link #replaceInferencePositionsInWildcard} for the bound of a wildcard, or for a
   * component type of such a bound. First views the subtype as the class of the supertype, so that
   * their type arguments correspond. For example, if {@code superBound} is {@code Pair<B, @Nullable
   * String>[]} for an inference variable B, and {@code viewBound} is {@code SubPair<@NonNull
   * U, @NonNull String>[]}, where {@code SubPair<X, Y>} extends {@code Pair<X, Y>}, then the result
   * is {@code Pair<@NonNull U, @Nullable String>[]}.
   *
   * @param superBound the bound of a wildcard type argument of a parameterized type, or a component
   *     type of that bound
   * @param viewBound the corresponding part of a view of a type as the class of that parameterized
   *     type
   * @param isLowerBounded true if {@code superBound} is from a lower bound, so that it must be a
   *     subtype of {@code viewBound}; false if it must be a supertype of {@code viewBound}
   * @return {@code superBound} with the positions that contain inference variables replaced by
   *     those of {@code viewBound}; or null if the subtype cannot be viewed as the class of the
   *     supertype
   */
  private static @Nullable AnnotatedTypeMirror replaceInferencePositionsInBound(
      AbstractType superBound, AbstractType viewBound, boolean isLowerBounded) {
    if (superBound.isUseOfVariable()) {
      return replaceUseOfVariable(superBound, viewBound);
    }
    if (superBound.getTypeKind() == TypeKind.ARRAY && viewBound.getTypeKind() == TypeKind.ARRAY) {
      // Recur on the component types rather than calling `asSuper` on the arrays, because javac's
      // Types#asSuper does not find a supertype that is an array type.
      AbstractType superComponent = superBound.getComponentType();
      AbstractType viewComponent = viewBound.getComponentType();
      if (superComponent == null || viewComponent == null) {
        return null;
      }
      AnnotatedTypeMirror newComponent =
          replaceInferencePositionsInBound(superComponent, viewComponent, isLowerBounded);
      if (newComponent == null) {
        return null;
      }
      // The component type of the result has the class of the component type of the supertype.
      AbstractType supertype = isLowerBounded ? viewBound : superBound;
      AnnotatedArrayType result = (AnnotatedArrayType) supertype.getAnnotatedType().deepCopy();
      result.setComponentType(newComponent);
      result.replaceAnnotations(viewBound.getAnnotatedType().getPrimaryAnnotations());
      result.replaceAnnotations(superBound.getAnnotatedType().getPrimaryAnnotations());
      return result;
    }

    AbstractType projectedSuperBound = superBound;
    AbstractType projectedViewBound = viewBound;
    if (isLowerBounded) {
      if (viewBound.getTypeKind() == TypeKind.DECLARED) {
        projectedSuperBound = superBound.asSuper(viewBound.getJavaType());
      }
    } else if (superBound.getTypeKind() == TypeKind.DECLARED) {
      projectedViewBound = viewBound.asSuper(superBound.getJavaType());
    }
    if (projectedSuperBound == null || projectedViewBound == null) {
      return null;
    }
    return replaceInferencePositions(projectedSuperBound, projectedViewBound);
  }

  /**
   * Returns true if this is a proper type whose upper bound (see {@link
   * IgnoredAnnotations#upperBoundIfTypeVariable}) is an intersection type, {@code superType} has a
   * type argument that is not a proper type, and at least two bounds of the intersection type give
   * views of this type as the class of {@code superType} whose type arguments differ at a position
   * where the type argument of {@code superType} is not a proper type. Then {@link
   * #asSuperThroughAgreeingBound} chooses among those views by the current bounds of the inference
   * variables in {@code superType}, and the choice determines the bounds that reducing the
   * constraint adds to those variables.
   *
   * <p>If the views differ only at positions where the type argument of {@code superType} is a
   * proper type, then the choice does not depend on the bounds of the inference variables, and
   * every choice adds the same bounds. For example, if this type is {@code H extends
   * NullableNonNullIHolder2<U> & NullableIHolder2<U>}, where those bounds extend {@code
   * IHolder2<@Nullable U, @NonNull String>} and {@code IHolder2<@Nullable U, @Nullable String>},
   * and {@code superType} is {@code IHolder2<B, @Nullable String>}, then either view makes B equal
   * to {@code @Nullable U}, so this method returns false.
   *
   * @param superType a parameterized declared type, which need not be a proper type
   * @return true if the choice that {@link #asSuperThroughAgreeingBound} makes for {@code
   *     superType} depends on the bounds of inference variables
   */
  public boolean hasDifferingIntersectionViews(AbstractType superType) {
    if (!isProper()) {
      return false;
    }
    List<AbstractType> superTypeArgs = superType.getTypeArguments();
    if (superTypeArgs == null) {
      return false;
    }
    List<Integer> nonProperArgIndexes = new ArrayList<>();
    for (int i = 0; i < superTypeArgs.size(); i++) {
      if (!superTypeArgs.get(i).isProper()) {
        nonProperArgIndexes.add(i);
      }
    }
    if (nonProperArgIndexes.isEmpty()) {
      return false;
    }
    AbstractType upperBound = IgnoredAnnotations.upperBoundIfTypeVariable(this);
    if (upperBound.getTypeKind() != TypeKind.INTERSECTION) {
      return false;
    }
    List<AbstractType> firstViewTypeArgs = null;
    for (AbstractType bound : upperBound.getIntersectionBounds()) {
      AbstractType view = bound.asSuper(superType.getJavaType());
      if (view == null || view.isRaw()) {
        continue;
      }
      List<AbstractType> viewTypeArgs = view.getTypeArguments();
      if (viewTypeArgs == null) {
        continue;
      }
      if (firstViewTypeArgs == null) {
        firstViewTypeArgs = viewTypeArgs;
      } else if (firstViewTypeArgs.size() != viewTypeArgs.size()) {
        return true;
      } else {
        for (int i : nonProperArgIndexes) {
          if (i >= viewTypeArgs.size()
              || !isSameAnnotatedType(firstViewTypeArgs.get(i), viewTypeArgs.get(i))) {
            return true;
          }
        }
      }
    }
    return false;
  }

  /**
   * Returns true if {@code type1} and {@code type2} are proper types with the same Java type and
   * the same annotations, including those nested in their enclosing types. Unlike {@link #equals},
   * this does not require the underlying Java types to be the same object, so it can compare views
   * through different bounds, such as two occurrences of {@code Pair<U, String>}. This does not use
   * the type hierarchy, which ignores enclosing types: it does not distinguish {@code
   * Outer<@Nullable U>.Inner} from {@code Outer<@NonNull U>.Inner}, but those give different bounds
   * to B when compared with {@code Outer<B>.Inner}. Returns false for two wildcards that are not
   * equal according to {@link #equals}, because no wildcard is the same type as another.
   *
   * <p>This method ignores the primary annotations of enclosing types, such as {@code @Nullable} in
   * {@code @Nullable Outer<U>.Inner}. An enclosing type is never a use of an inference variable, so
   * its primary annotations give no inference variable a bound.
   *
   * @param type1 a type
   * @param type2 a type
   * @return true if {@code type1} and {@code type2} are the same proper type, ignoring the primary
   *     annotations of enclosing types
   */
  private boolean isSameAnnotatedType(AbstractType type1, AbstractType type2) {
    if (!(type1 instanceof ProperType) || !(type2 instanceof ProperType)) {
      return false;
    }
    if ((type1.getTypeKind() == TypeKind.WILDCARD || type2.getTypeKind() == TypeKind.WILDCARD)
        && !type1.equals(type2)) {
      return false;
    }
    // Do this comparison even if `type1.equals(type2)`, because #equals compares enclosing types
    // only by whether they are mutual subtypes, which does not require their annotations to be the
    // same everywhere.
    return new SameTypeAtmComparer(typeFactory.getProcessingEnv(), true)
        .visit(type1.getAnnotatedType(), type2.getAnnotatedType(), null);
  }

  /**
   * Returns true if the constraints on the type arguments of {@code s} and {@code t}, and on those
   * of their enclosing types, are consistent with the current bounds of the inference variables;
   * see {@link #isConsistentWithVariableBounds}. If the two types are not parameterizations of the
   * same class, then this method returns true.
   *
   * <p>This method follows the reduction of a subtyping or equality constraint between two
   * parameterizations of a class. Subtyping requires that each type argument of {@code t} contain
   * that of {@code s}, and that the enclosing type of {@code s} be a subtype of that of {@code t}.
   * Equality requires that the type arguments, and the enclosing types, be equal.
   *
   * @param s a type
   * @param t a type; one of {@code s} and {@code t} is a view of a type as the class of a
   *     parameterized type, or a part of that view, and the other is the corresponding part of that
   *     parameterized type
   * @param kind {@code SUBTYPE} if {@code s} must be a subtype of {@code t}, or {@code
   *     TYPE_EQUALITY} if they must be equal
   * @param impliedBounds the bounds that the parts of the view that have already been checked give
   *     to inference variables; this method adds to it
   * @return true if the type arguments of {@code s} and {@code t}, and those of their enclosing
   *     types, are consistent with the current bounds of the inference variables and with {@code
   *     impliedBounds}
   */
  private boolean typeArgumentsAreConsistentWithVariableBounds(
      AbstractType s, AbstractType t, Constraint.Kind kind, List<ImpliedBound> impliedBounds) {
    if (s.getTypeKind() != TypeKind.DECLARED
        || t.getTypeKind() != TypeKind.DECLARED
        || s.isRaw()
        || t.isRaw()
        || !((DeclaredType) s.getJavaType())
            .asElement()
            .equals(((DeclaredType) t.getJavaType()).asElement())) {
      return true;
    }
    List<AbstractType> sArgs = s.getTypeArguments();
    List<AbstractType> tArgs = t.getTypeArguments();
    if (sArgs == null || tArgs == null || sArgs.size() != tArgs.size()) {
      return true;
    }
    Constraint.Kind argKind =
        kind == Constraint.Kind.SUBTYPE ? Constraint.Kind.CONTAINED : Constraint.Kind.TYPE_EQUALITY;
    for (int i = 0; i < sArgs.size(); i++) {
      if (!isConsistentWithVariableBounds(sArgs.get(i), tArgs.get(i), argKind, impliedBounds)) {
        return false;
      }
    }
    // getTypeArguments() omits the type arguments of the enclosing type.
    AbstractType sEnclosing = s.getEnclosingType();
    AbstractType tEnclosing = t.getEnclosingType();
    return sEnclosing == null
        || tEnclosing == null
        || isConsistentWithVariableBounds(sEnclosing, tEnclosing, kind, impliedBounds);
  }

  /**
   * Returns true if the constraint of kind {@code kind} between {@code s} and {@code t} is
   * consistent with the current bounds of the inference variables. Exactly one of {@code s} and
   * {@code t} contains inference variables: it is a part of a parameterized type, and the other,
   * which is a proper type, is the corresponding part of a view of a type as the class of that
   * parameterized type. (If both are proper types, then this method returns true, because the
   * constraint gives no bound to an inference variable.)
   *
   * <p>This method follows the reduction of the constraint (see {@link
   * org.checkerframework.framework.util.typeinference8.constraint.Typing#reduce}), to find the
   * bounds that the reduction gives to inference variables. The constraint is consistent if each
   * such bound is compatible with the variable's current proper bounds. If a use of a variable has
   * a primary annotation, then the primary annotations of the bound that it gives are ignored.
   *
   * <p>An equal bound X is compatible with the bounds of a variable if each proper lower bound of
   * the variable is a subtype of X, X is a subtype of each proper upper bound, and X has the same
   * annotations as each proper equal bound of the same Java type; and also, unless the annotations
   * of X are ignored, each qualifier lower bound of the variable is a subtype of the primary
   * qualifier of X in the same hierarchy, that qualifier is a subtype of each qualifier upper
   * bound, and it is equivalent to each qualifier equal bound. A qualifier bound comes from a
   * constraint such as {@code null <: B}, which gives B no type lower bound.
   *
   * <p>An upper bound X must also be compatible with each proper upper bound Y of the variable: if
   * X and Y have supertypes that are parameterizations of the same class, then incorporation
   * requires the type arguments of those supertypes to be equal; see {@link
   * VariableBounds#areCompatibleUpperBounds}.
   *
   * <p>The constraint {@code X <= B}, where B is a use of an inference variable, reduces to {@code
   * X = B}; so if X is not compatible with the bounds of B, then incorporation fails.
   *
   * <p>If {@code t} is a declared type or an array type that contains a use of an inference
   * variable, then {@code s <= t} reduces to the equality of their type arguments (including those
   * of their enclosing types) or component types. So those are checked in the same way, at any
   * depth: for example, if {@code t} is {@code Pair<B, @Nullable String>} and {@code s} is {@code
   * Pair<@NonNull U, @Nullable String>}, then {@code @NonNull U} must be compatible with the bounds
   * of B.
   *
   * <p>The constraint {@code X <= ? extends B} reduces to {@code X <: B}, and {@code X <= ? super
   * B} reduces to {@code B <: X}. So X must be compatible with the bounds of B only as a lower
   * bound or as an upper bound of B. For example, {@code @NonNull U} is compatible with an equal
   * bound {@code @Nullable U} of B if {@code t} is {@code ? extends B}, but not if it is {@code ?
   * super B} or B. By contrast, if the wildcards {@code ? extends X} and {@code ? extends B} must
   * be equal, as when they are the type arguments in {@code List<? extends X> <= List<? extends
   * B>}, then X must be compatible with the bounds of B as an equal bound.
   *
   * <p>If the parameterized type contains more than one use of a variable, then the bounds that the
   * view gives that variable must also be compatible with one another. For example, if the type
   * arguments of the parameterized type are {@code <B, B>}, then the type arguments {@code
   * <@NonNull U, @NonNull U>} of a view are consistent, but {@code <@Nullable U, @NonNull U>} are
   * not, even if B has no bounds.
   *
   * @param s the left-hand side of the constraint
   * @param t the right-hand side of the constraint
   * @param kind the kind of the constraint: {@code SUBTYPE}, {@code CONTAINED}, or {@code
   *     TYPE_EQUALITY}
   * @param impliedBounds the bounds that the parts of the view that have already been checked give
   *     to inference variables; this method adds to it
   * @return true if the constraint is consistent with the current bounds of the inference variables
   *     and with {@code impliedBounds}
   */
  private boolean isConsistentWithVariableBounds(
      AbstractType s, AbstractType t, Constraint.Kind kind, List<ImpliedBound> impliedBounds) {
    if (s.isProper() == t.isProper()) {
      return true;
    }

    boolean sIsWildcard = s.getTypeKind() == TypeKind.WILDCARD;
    boolean tIsWildcard = t.getTypeKind() == TypeKind.WILDCARD;
    if (kind == Constraint.Kind.CONTAINED) {
      if (!tIsWildcard) {
        return isConsistentWithVariableBounds(s, t, Constraint.Kind.TYPE_EQUALITY, impliedBounds);
      } else if (t.isUpperBoundedWildcard()) {
        AbstractType tBound = t.getWildcardUpperBound();
        if (!sIsWildcard) {
          return isConsistentWithVariableBounds(s, tBound, Constraint.Kind.SUBTYPE, impliedBounds);
        } else if (s.isLowerBoundedWildcard()) {
          return isConsistentWithVariableBounds(
              s.getWildcardLowerBound(), tBound, Constraint.Kind.TYPE_EQUALITY, impliedBounds);
        } else {
          return isConsistentWithVariableBounds(
              s.getWildcardUpperBound(), tBound, Constraint.Kind.SUBTYPE, impliedBounds);
        }
      } else if (t.isLowerBoundedWildcard()) {
        AbstractType tBound = t.getWildcardLowerBound();
        if (!sIsWildcard) {
          return isConsistentWithVariableBounds(tBound, s, Constraint.Kind.SUBTYPE, impliedBounds);
        } else if (s.isLowerBoundedWildcard()) {
          return isConsistentWithVariableBounds(
              tBound, s.getWildcardLowerBound(), Constraint.Kind.SUBTYPE, impliedBounds);
        }
      }
      return true;
    }

    if (sIsWildcard || tIsWildcard) {
      // Two wildcards are equal if their bounds are.  A wildcard is not equal to any other type;
      // then the Java types differ, for every view.
      if (kind != Constraint.Kind.TYPE_EQUALITY || !sIsWildcard || !tIsWildcard) {
        return true;
      }
      if (s.isLowerBoundedWildcard() && t.isLowerBoundedWildcard()) {
        return isConsistentWithVariableBounds(
            s.getWildcardLowerBound(), t.getWildcardLowerBound(), kind, impliedBounds);
      } else if (!s.isLowerBoundedWildcard() && !t.isLowerBoundedWildcard()) {
        return isConsistentWithVariableBounds(
            s.getWildcardUpperBound(), t.getWildcardUpperBound(), kind, impliedBounds);
      }
      return true;
    }

    if (s instanceof UseOfVariable || t instanceof UseOfVariable) {
      return useIsConsistentWithVariableBounds(s, t, kind, false, impliedBounds);
    }

    if (t.getTypeKind() == TypeKind.DECLARED) {
      AbstractType sView = s;
      if (kind == Constraint.Kind.SUBTYPE) {
        // View the subtype as the class of the supertype, so that their type arguments correspond.
        // As the reduction does, capture a proper subtype first.
        if (!t.isRaw() && s.isProper() && s.isWildcardParameterizedType()) {
          sView = s.capture(context);
        }
        sView = sView.asSuper(t.getJavaType());
      }
      return sView == null
          || typeArgumentsAreConsistentWithVariableBounds(sView, t, kind, impliedBounds);
    }
    if (kind == Constraint.Kind.SUBTYPE
        && t.getTypeKind() == TypeKind.TYPEVAR
        && t.isLowerBoundTypeVariable()) {
      // As the reduction does, compare with the lower bound of a captured type variable.
      return isConsistentWithVariableBounds(s, t.getTypeVarLowerBound(), kind, impliedBounds);
    }
    if (t.getTypeKind() == TypeKind.ARRAY) {
      // As the reduction does, view the subtype, which can be a captured type variable whose upper
      // bound is an array type, as an array type.
      AbstractType sArray = kind == Constraint.Kind.SUBTYPE ? s.getMostSpecificArrayType() : s;
      if (sArray == null || sArray.getTypeKind() != TypeKind.ARRAY) {
        return true;
      }
      AbstractType sComponent = sArray.getComponentType();
      AbstractType tComponent = t.getComponentType();
      if (sComponent == null || tComponent == null) {
        return true;
      }
      if (sComponent instanceof UseOfVariable || tComponent instanceof UseOfVariable) {
        // If array subtyping is invariant, then the reduction requires the primary qualifiers of
        // the component types to be equal, though it relates the component types by subtyping.
        return useIsConsistentWithVariableBounds(
            sComponent,
            tComponent,
            kind,
            typeFactory.getTypeHierarchy().hasInvariantArrayComponents(),
            impliedBounds);
      }
      return isConsistentWithVariableBounds(sComponent, tComponent, kind, impliedBounds);
    }
    return true;
  }

  /**
   * Returns true if the constraint of kind {@code kind} between {@code s} and {@code t}, one of
   * which is a use of an inference variable, is consistent with the current bounds of that variable
   * and with {@code impliedBounds}; see {@link #isConsistentWithVariableBounds}. Returns true if
   * the other one is not a proper type.
   *
   * @param s the left-hand side of the constraint, which is not a wildcard
   * @param t the right-hand side of the constraint, which is not a wildcard
   * @param kind the kind of the constraint: {@code SUBTYPE} or {@code TYPE_EQUALITY}
   * @param qualifiersMustMatch true if the primary qualifiers of {@code s} and {@code t} must be
   *     equal, even if {@code kind} is {@code SUBTYPE}
   * @param impliedBounds the bounds that the parts of the view that have already been checked give
   *     to inference variables; this method adds to it
   * @return true if the constraint is consistent with the current bounds of the inference variable
   *     and with {@code impliedBounds}
   */
  private boolean useIsConsistentWithVariableBounds(
      AbstractType s,
      AbstractType t,
      Constraint.Kind kind,
      boolean qualifiersMustMatch,
      List<ImpliedBound> impliedBounds) {
    boolean isSubtype = kind == Constraint.Kind.SUBTYPE;
    if (t instanceof UseOfVariable use && s instanceof ProperType bound) {
      return isConsistentBoundOfUse(
          use,
          bound,
          isSubtype ? VariableBounds.BoundKind.LOWER : VariableBounds.BoundKind.EQUAL,
          qualifiersMustMatch,
          impliedBounds);
    } else if (s instanceof UseOfVariable use && t instanceof ProperType bound) {
      return isConsistentBoundOfUse(
          use,
          bound,
          isSubtype ? VariableBounds.BoundKind.UPPER : VariableBounds.BoundKind.EQUAL,
          qualifiersMustMatch,
          impliedBounds);
    }
    return true;
  }

  /**
   * Returns true if {@code bound}, as a bound of the inference variable that {@code use} is a use
   * of, is compatible with the current proper bounds of that variable and with {@code
   * impliedBounds}. If so, adds the bound to {@code impliedBounds}. If {@code use} has a primary
   * annotation, then the primary annotations of {@code bound} are ignored, but not the annotations
   * nested in it, such as those of its type arguments.
   *
   * @param use a use of an inference variable
   * @param bound a part of a view that is not a wildcard
   * @param kind the kind of bound that {@code bound} is for the variable
   * @param qualifiersMustMatch true if the primary qualifiers of the variable must equal those of
   *     {@code bound}, whatever {@code kind} is
   * @param impliedBounds the bounds that the parts of the view that have already been checked give
   *     to inference variables; this method adds to it
   * @return true if {@code bound} is compatible with the current bounds of the variable and with
   *     {@code impliedBounds}
   */
  private boolean isConsistentBoundOfUse(
      UseOfVariable use,
      ProperType bound,
      VariableBounds.BoundKind kind,
      boolean qualifiersMustMatch,
      List<ImpliedBound> impliedBounds) {
    // A use with a primary annotation gives the variable a bound whose primary annotations are
    // ignored (see UseOfVariable#addBound).  The annotations nested in the bound still constrain
    // the variable.
    ProperType variableBound =
        use.getAnnotatedType().getPrimaryAnnotations().isEmpty()
            ? bound
            : bound.withAnnotatedType(bound.getAnnotatedType(), true);
    ImpliedBound impliedBound =
        new ImpliedBound(use.getVariable(), variableBound, kind, qualifiersMustMatch);
    VariableBounds variableBounds = use.getVariable().getBounds();
    if (!isConsistentWithBounds(variableBound, variableBounds, kind)
        || (qualifiersMustMatch && !qualifiersMatchBounds(variableBound, variableBounds))
        || !isConsistentWithImpliedBounds(impliedBound, impliedBounds)) {
      return false;
    }
    impliedBounds.add(impliedBound);
    return true;
  }

  /**
   * A bound that viewing a type as the class of a parameterized type gives to an inference variable
   * in that parameterized type. For example, the view {@code IHolder2<@Nullable U, @NonNull U>} as
   * the class of {@code IHolder2<B, ? extends B>} gives B the equal bound {@code @Nullable U} and
   * the lower bound {@code @NonNull U}.
   *
   * @param variable an inference variable
   * @param type the bound, which is not a wildcard
   * @param kind the kind of bound that {@code type} is for {@code variable}
   * @param qualifiersMustMatch true if the primary qualifiers of {@code variable} must equal those
   *     of {@code type}, whatever {@code kind} is
   */
  private record ImpliedBound(
      Variable variable,
      ProperType type,
      VariableBounds.BoundKind kind,
      boolean qualifiersMustMatch) {

    /**
     * Returns true if this requires the primary qualifiers of {@code type} to be subtypes of those
     * of {@code variable}.
     *
     * @return true if the qualifiers of {@code type} are a lower bound of those of {@code variable}
     */
    boolean qualifiersAreLowerBound() {
      return qualifiersMustMatch || kind != VariableBounds.BoundKind.UPPER;
    }

    /**
     * Returns true if this requires the primary qualifiers of {@code type} to be supertypes of
     * those of {@code variable}.
     *
     * @return true if the qualifiers of {@code type} are an upper bound of those of {@code
     *     variable}
     */
    boolean qualifiersAreUpperBound() {
      return qualifiersMustMatch || kind != VariableBounds.BoundKind.LOWER;
    }
  }

  /**
   * Returns true if {@code impliedBound} is compatible with each bound in {@code impliedBounds} for
   * the same inference variable. Two bounds are compatible if some type can satisfy both: for
   * example, the equal bound {@code @Nullable U} is compatible with the lower bound {@code @NonNull
   * U}, but not with the upper bound {@code @NonNull U}.
   *
   * @param impliedBound a bound that a view gives to an inference variable
   * @param impliedBounds other bounds that the same view gives to inference variables
   * @return true if {@code impliedBound} is compatible with {@code impliedBounds}
   */
  private boolean isConsistentWithImpliedBounds(
      ImpliedBound impliedBound, List<ImpliedBound> impliedBounds) {
    ProperType type = impliedBound.type();
    VariableBounds.BoundKind kind = impliedBound.kind();
    for (ImpliedBound other : impliedBounds) {
      if (other.variable() != impliedBound.variable()) {
        continue;
      }
      boolean consistent;
      if (other.kind() == VariableBounds.BoundKind.EQUAL) {
        consistent = isConsistentWithEqualBound(type, kind, other.type());
      } else if (kind == VariableBounds.BoundKind.EQUAL) {
        consistent = isConsistentWithEqualBound(other.type(), other.kind(), type);
      } else if (kind == other.kind()) {
        // Any two lower bounds are compatible.  The primary qualifiers of two upper bounds can
        // differ, but not the type arguments of a class that is a supertype of both.
        consistent =
            kind == VariableBounds.BoundKind.LOWER
                || impliedBound.variable().getBounds().areCompatibleUpperBounds(type, other.type());
      } else {
        ProperType lower = kind == VariableBounds.BoundKind.LOWER ? type : other.type();
        ProperType upper = kind == VariableBounds.BoundKind.LOWER ? other.type() : type;
        consistent = lower.isSubType(upper) == ConstraintSet.TRUE;
      }
      if (!consistent) {
        return false;
      }
      if ((impliedBound.qualifiersMustMatch() || other.qualifiersMustMatch())
          && !type.ignoreAnnotations
          && !other.type().ignoreAnnotations) {
        Set<AbstractQualifier> quals = type.getQualifiers();
        Set<AbstractQualifier> otherQuals = other.type().getQualifiers();
        if ((impliedBound.qualifiersAreLowerBound()
                && other.qualifiersAreUpperBound()
                && !qualifiersAreSubtypes(quals, otherQuals))
            || (impliedBound.qualifiersAreUpperBound()
                && other.qualifiersAreLowerBound()
                && !qualifiersAreSubtypes(otherQuals, quals))) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * Returns true if an inference variable whose current bounds are {@code bounds} can have the
   * primary qualifiers of {@code type}: they are supertypes of the qualifiers of each lower bound,
   * subtypes of those of each upper bound, and equal to those of each equal bound. Ignores each
   * bound that is not a proper type or whose annotations are ignored, and returns true if the
   * annotations of {@code type} are ignored.
   *
   * <p>If array subtyping is invariant, then the reduction of a subtype constraint between two
   * array types requires this of a component type that is a use of an inference variable. This
   * method compares only primary qualifiers, because the Java types of the component types can
   * differ.
   *
   * @param type a proper type that is not a wildcard
   * @param bounds the bounds of an inference variable
   * @return true if the primary qualifiers of {@code type} are compatible with {@code bounds}
   */
  private boolean qualifiersMatchBounds(ProperType type, VariableBounds bounds) {
    if (type.ignoreAnnotations) {
      return true;
    }
    Set<AbstractQualifier> quals = type.getQualifiers();
    for (VariableBounds.BoundKind kind : VariableBounds.BoundKind.values()) {
      List<Set<AbstractQualifier>> boundQuals = new ArrayList<>();
      boundQuals.add(bounds.getQualifierBoundsOfKind(kind));
      for (AbstractType bound : bounds.getBoundsOfKind(kind)) {
        if (bound instanceof ProperType
            && bound.getTypeKind() != TypeKind.WILDCARD
            && !bound.ignoreAnnotations) {
          boundQuals.add(bound.getQualifiers());
        }
      }
      for (Set<AbstractQualifier> otherQuals : boundQuals) {
        if ((kind != VariableBounds.BoundKind.UPPER && !qualifiersAreSubtypes(otherQuals, quals))
            || (kind != VariableBounds.BoundKind.LOWER
                && !qualifiersAreSubtypes(quals, otherQuals))) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * Returns true if an inference variable that is equal to {@code equalBound} can also have the
   * bound {@code type}. If {@code kind} is {@code EQUAL} and the Java types of {@code type} and
   * {@code equalBound} differ, then this method returns true, because the two types cannot be
   * compared by their annotations.
   *
   * @param type a proper type that is not a wildcard
   * @param kind the kind of bound that {@code type} is for the inference variable
   * @param equalBound a proper type that is not a wildcard and that is an equal bound of the
   *     inference variable
   * @return true if {@code type}, as a bound of kind {@code kind}, is compatible with {@code
   *     equalBound}
   */
  private boolean isConsistentWithEqualBound(
      ProperType type, VariableBounds.BoundKind kind, ProperType equalBound) {
    return switch (kind) {
      case LOWER -> type.isSubType(equalBound) == ConstraintSet.TRUE;
      case UPPER -> equalBound.isSubType(type) == ConstraintSet.TRUE;
      case EQUAL ->
          !context.modelTypes.isSameType(equalBound.getJavaType(), type.getJavaType())
              || type.checkAnnotationEquality(equalBound) == ConstraintSet.TRUE;
    };
  }

  /**
   * Returns true if {@code type} is compatible with {@code bounds}, the current bounds of an
   * inference variable; see {@link #isConsistentWithVariableBounds}.
   *
   * @param type a proper type that is not a wildcard
   * @param bounds the bounds of an inference variable
   * @param kind the kind of bound that {@code type} would be for the inference variable
   * @return true if adding {@code type} as a bound of kind {@code kind} is compatible with the
   *     proper bounds of {@code bounds}
   */
  private boolean isConsistentWithBounds(
      ProperType type, VariableBounds bounds, VariableBounds.BoundKind kind) {
    // The variable is a supertype of `type`, so each upper bound of the variable is too.
    boolean isLower = kind != VariableBounds.BoundKind.UPPER;
    // The variable is a subtype of `type`, so each lower bound of the variable is too.
    boolean isUpper = kind != VariableBounds.BoundKind.LOWER;
    if (isUpper) {
      for (ProperType lower : bounds.findProperLowerBounds()) {
        if (lower.isSubType(type) != ConstraintSet.TRUE) {
          return false;
        }
      }
    }
    if (isLower) {
      for (ProperType upper : bounds.findProperUpperBounds()) {
        if (type.isSubType(upper) != ConstraintSet.TRUE) {
          return false;
        }
      }
    }
    if (kind == VariableBounds.BoundKind.UPPER) {
      for (ProperType upper : bounds.findProperUpperBounds()) {
        if (!bounds.areCompatibleUpperBounds(type, upper)) {
          return false;
        }
      }
    }
    for (AbstractType equal : bounds.getBoundsOfKind(VariableBounds.BoundKind.EQUAL)) {
      if (!(equal instanceof ProperType properEqual)
          || properEqual.getTypeKind() == TypeKind.WILDCARD) {
        continue;
      }
      if (!isConsistentWithEqualBound(type, kind, properEqual)) {
        return false;
      }
    }
    if (type.ignoreAnnotations) {
      return true;
    }
    Set<AbstractQualifier> quals = type.getQualifiers();
    Set<AbstractQualifier> equalQuals =
        bounds.getQualifierBoundsOfKind(VariableBounds.BoundKind.EQUAL);
    if (isUpper
        && (!qualifiersAreSubtypes(
                bounds.getQualifierBoundsOfKind(VariableBounds.BoundKind.LOWER), quals)
            || !qualifiersAreSubtypes(equalQuals, quals))) {
      return false;
    }
    if (isLower
        && (!qualifiersAreSubtypes(
                quals, bounds.getQualifierBoundsOfKind(VariableBounds.BoundKind.UPPER))
            || !qualifiersAreSubtypes(quals, equalQuals))) {
      return false;
    }
    return true;
  }

  /**
   * Returns true if each qualifier in {@code subs} is a subtype of each qualifier in {@code sups}
   * that is in the same hierarchy, considering only pairs of qualifiers that are not qualifier
   * variables. This is the comparison that incorporation makes when it reduces a {@code
   * QualifierTyping} constraint between two such qualifiers.
   *
   * @param subs the potential subtypes
   * @param sups the potential supertypes
   * @return true if each qualifier of {@code subs} is a subtype of each qualifier of {@code sups}
   *     in the same hierarchy, where neither is a qualifier variable
   */
  private boolean qualifiersAreSubtypes(
      Set<? extends AbstractQualifier> subs, Set<? extends AbstractQualifier> sups) {
    QualifierHierarchy qh = typeFactory.getQualifierHierarchy();
    for (AbstractQualifier sub : subs) {
      if (!(sub instanceof Qualifier subQual)) {
        continue;
      }
      for (AbstractQualifier sup : sups) {
        if (sup instanceof Qualifier supQual
            && sub.sameHierarchy(sup)
            && !qh.isSubtypeQualifiersOnly(subQual.getAnnotation(), supQual.getAnnotation())) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * If this {@link AbstractType} is a functional interface type, then {@code functionType} is its
   * function type. Otherwise, {@code functionType} is null. Initialized by {@link
   * #getFunctionType()}.
   */
  protected @Nullable AnnotatedExecutableType functionType = null;

  /**
   * Returns true if this {@link AbstractType} is a functional interface type.
   *
   * @return true if this {@link AbstractType} is a functional interface type
   */
  public boolean isFunctionalInterface() {
    return TypesUtils.isFunctionalInterface(getJavaType(), context.env);
  }

  /**
   * If this {@link AbstractType} is a functional interface type, then its function type is
   * returned. Otherwise, returns null.
   *
   * @return the function type of this {@link AbstractType} if it is a functional interface type;
   *     otherwise, null
   */
  @Nullable AnnotatedExecutableType getFunctionType() {
    if (functionType == null && TypesUtils.isFunctionalInterface(getJavaType(), context.env)) {
      ExecutableElement element = TypesUtils.findFunction(getJavaType(), context.env);
      AnnotatedTypeMirror groundType = makeGroundTargetType(getAnnotatedType(), typeFactory);
      functionType =
          AnnotatedTypes.asMemberOf(context.modelTypes, typeFactory, groundType, element);
    }
    return functionType;
  }

  /**
   * Returns the ground target type of {@code type}, which is a functional interface type. For a raw
   * {@link AnnotatedDeclaredType}, this is its erasure, so that its function type is erased too.
   * For any other {@link AnnotatedDeclaredType}, this is {@link #makeGround(AnnotatedDeclaredType,
   * AnnotatedTypeFactory)}. For an intersection type that induces a notional functional interface
   * (<a href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-9.html#jls-9.9">JLS section
   * 9.9</a>), each bound is made ground; this is the annotated-type analog of the notional
   * interface that {@code TypesUtils.findFunction} creates for such a type. {@code
   * AnnotatedTypes.asMemberOf} then finds the bound that declares the function, just as javac
   * computes the function type as a member of the intersection type.
   *
   * @param type a functional interface type
   * @param typeFactory the type factory
   * @return the ground target type of {@code type}
   */
  private static AnnotatedTypeMirror makeGroundTargetType(
      AnnotatedTypeMirror type, AnnotatedTypeFactory typeFactory) {
    switch (type.getKind()) {
      case DECLARED -> {
        AnnotatedDeclaredType declaredType = (AnnotatedDeclaredType) type;
        if (declaredType.isUnderlyingTypeRaw()) {
          // JLS 9.9: "The function type of the raw type of a generic functional interface
          // I<...> is the erasure of the function type of the generic functional interface
          // I<...>."  Returning the erasure is enough to erase the function type, because
          // AnnotatedTypes.asMemberOf erases a member that is accessed through a raw receiver.
          return declaredType.getErased();
        }
        return makeGround(declaredType, typeFactory);
      }
      case INTERSECTION -> {
        AnnotatedIntersectionType intersection = ((AnnotatedIntersectionType) type).shallowCopy();
        List<AnnotatedTypeMirror> groundBounds = new ArrayList<>(intersection.getBounds().size());
        for (AnnotatedTypeMirror bound : intersection.getBounds()) {
          groundBounds.add(makeGroundTargetType(bound, typeFactory));
        }
        intersection.setBounds(groundBounds);
        return intersection;
      }
      default -> {
        return type;
      }
    }
  }

  /**
   * If this type is a functional interface whose function type has a non-void return type, then
   * this method returns that return type. Otherwise, returns null.
   *
   * <p>Note that a null result does not distinguish between the two reasons for it: this type is
   * not a functional interface, or the return type of its function type is void.
   *
   * @return the return type of the function type of this type, or null if this type is not a
   *     functional interface or its function type returns void
   */
  public @Nullable AbstractType getFunctionTypeReturnType() {
    if (isFunctionalInterface()) {
      AnnotatedExecutableType aet = getFunctionType();
      assert aet != null : "@AssumeAssertion(nullness): this is a functional interface";
      AnnotatedTypeMirror returnType = aet.getReturnType();
      if (returnType.getKind() == TypeKind.VOID || returnType.getKind() == TypeKind.NONE) {
        return null;
      }
      return create(returnType, false);
    } else {
      return null;
    }
  }

  /**
   * If this type is a functional interface, then this method returns the parameter types of the
   * function type of that functional interface. Otherwise, it returns null.
   *
   * <p>Each call returns a new list, which the caller can modify.
   *
   * @return the parameter types of the function type of this type, or null if no function type
   *     exists
   */
  public @Nullable List<AbstractType> getFunctionTypeParameterTypes() {
    if (isFunctionalInterface()) {
      AnnotatedExecutableType functionType = getFunctionType();
      assert functionType != null : "@AssumeAssertion(nullness): this is a functional interface";
      List<AbstractType> params = new ArrayList<>();
      for (AnnotatedTypeMirror param : functionType.getParameterTypes()) {
        params.add(create(param, false));
      }
      return params;
    } else {
      return null;
    }
  }

  /**
   * Makes {@code type} ground, which basically changes any wildcards to their bounds. See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html#jls-15.27.3">JLS section
   * 15.27.3</a>.
   *
   * <p>This method implements the non-wildcard parameterization of <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-9.html#jls-9.9">JLS section
   * 9.9</a>, for an {@link AnnotatedDeclaredType}. The method {@code
   * Expression.nonWildcardParameterization} implements the same rule for an {@link AbstractType}.
   *
   * @param type a type to ground
   * @param typeFactory type factory
   * @return the ground type
   */
  // TODO: Unify this method with Expression.nonWildcardParameterization.
  static AnnotatedDeclaredType makeGround(
      AnnotatedDeclaredType type, AnnotatedTypeFactory typeFactory) {
    Element e = type.getUnderlyingType().asElement();
    AnnotatedDeclaredType decl = typeFactory.getAnnotatedType((TypeElement) e);
    Iterator<AnnotatedTypeMirror> bounds = decl.getTypeArguments().iterator();

    Map<TypeVariable, AnnotatedTypeMirror> typeVarToTypeArg = new HashMap<>();
    for (AnnotatedTypeMirror pn : type.getTypeArguments()) {
      AnnotatedTypeVariable typeVariable = (AnnotatedTypeVariable) bounds.next();
      if (pn.getKind() != TypeKind.WILDCARD) {
        typeVarToTypeArg.put(typeVariable.getUnderlyingType(), pn);
        continue;
      }
      AnnotatedWildcardType wildcardType = (AnnotatedWildcardType) pn;
      if (wildcardType.getSuperBound().getKind() == TypeKind.NULL) {
        // › If Ai is a upper-bounded wildcard ? extends Ui, then Ti = glb(Ui, Bi)
        typeVarToTypeArg.put(
            typeVariable.getUnderlyingType(),
            AnnotatedTypes.annotatedGLB(
                typeFactory, typeVariable.getUpperBound(), wildcardType.getExtendsBound()));
      } else {
        typeVarToTypeArg.put(typeVariable.getUnderlyingType(), wildcardType.getSuperBound());
      }
    }
    return (AnnotatedDeclaredType)
        typeFactory.getTypeVarSubstitutor().substitute(typeVarToTypeArg, decl.asUse());
  }

  /**
   * Returns true if the type is a raw type.
   *
   * @return true if the type is a raw type
   */
  public boolean isRaw() {
    if (getAnnotatedType().getKind() == TypeKind.DECLARED) {
      return ((AnnotatedDeclaredType) getAnnotatedType()).isUnderlyingTypeRaw();
    }
    return false;
  }

  /**
   * Returns a new type that is the same type as this one, but whose type arguments are {@code
   * args}.
   *
   * @param args a list of type arguments
   * @return a new type that is the same type as this one, but whose type arguments are {@code args}
   */
  public AbstractType replaceTypeArgs(List<AbstractType> args) {
    DeclaredType declaredType = (DeclaredType) getJavaType();
    TypeMirror[] newArgs = new TypeMirror[args.size()];
    int i = 0;
    for (AbstractType t : args) {
      newArgs[i++] = t.getJavaType();
    }
    TypeMirror newTypeJava =
        context.env.getTypeUtils().getDeclaredType((TypeElement) declaredType.asElement(), newArgs);

    AnnotatedDeclaredType newType =
        (AnnotatedDeclaredType)
            AnnotatedTypeMirror.createType(
                newTypeJava, typeFactory, getAnnotatedType().isDeclaration());
    List<AnnotatedTypeMirror> argTypes = new ArrayList<>();
    for (AbstractType arg : args) {
      argTypes.add(arg.getAnnotatedType());
    }
    newType.setTypeArguments(argTypes);
    newType.replaceAnnotations(getAnnotatedType().getPrimaryAnnotations());
    return create(newType, ignoreAnnotations);
  }

  /**
   * Returns true if this type is a parameterized class or interface type, an inner class type of a
   * parameterized class or interface type (directly or indirectly), or a raw type.
   *
   * @return true if this type is a parameterized type or a raw type
   */
  // A raw type is not a parameterized type as JLS 4.5 defines the term, so this method is more
  // permissive than the "parameterized type" of JLS 18.2.3 and 18.5.2.1.
  // TODO: Determine whether those two rules should treat raw types as parameterized types, and if
  // not, use a different predicate there.
  public boolean isParameterizedType() {
    return ((Type) getJavaType()).isParameterized() || ((Type) getJavaType()).isRaw();
  }

  /**
   * Returns the most specific array type that is a supertype of this type, or null if one doesn't
   * exist.
   *
   * @return the most specific array type that is a supertype of this type, or null if one doesn't
   *     exist
   */
  public @Nullable AbstractType getMostSpecificArrayType() {
    if (getTypeKind() == TypeKind.ARRAY) {
      return this;
    } else if (TypesUtils.isObject(getJavaType())) {
      return null;
    } else {
      AnnotatedTypeMirror msat = mostSpecificArrayType(getAnnotatedType());
      if (msat != null) {
        return create(msat, ignoreAnnotations);
      }
      return null;
    }
  }

  /**
   * Returns the most specific array type, that is, the first supertype of {@code type} that is an
   * array.
   *
   * @param type annotated type mirror
   * @return the first supertype of {@code type} that is an array
   */
  private static @Nullable AnnotatedTypeMirror mostSpecificArrayType(AnnotatedTypeMirror type) {
    if (type.getKind() == TypeKind.ARRAY) {
      return type;
    } else if (TypesUtils.isObject(type.getUnderlyingType())) {
      return null;
    } else {
      for (AnnotatedTypeMirror superType : type.directSupertypes()) {
        AnnotatedTypeMirror arrayType = mostSpecificArrayType(superType);
        if (arrayType != null) {
          return arrayType;
        }
      }
      return null;
    }
  }

  /**
   * Returns true if this type is a primitive array.
   *
   * @return true if this type is a primitive array
   */
  public boolean isPrimitiveArray() {
    return getJavaType().getKind() == TypeKind.ARRAY
        && ((ArrayType) getJavaType()).getComponentType().getKind().isPrimitive();
  }

  /**
   * Assuming this type is an intersection type, returns the bounds in this type.
   *
   * @return the bounds in this type, assuming it is an intersection type
   */
  public List<AbstractType> getIntersectionBounds() {
    return create(getAnnotatedType().directSupertypes(), ignoreAnnotations);
  }

  /**
   * Assuming this type is a type variable, returns the upper bound of this type.
   *
   * @return the upper bound of this type, assuming it is a type variable
   */
  public AbstractType getTypeVarUpperBound() {
    return create(((AnnotatedTypeVariable) getAnnotatedType()).getUpperBound(), ignoreAnnotations);
  }

  /**
   * Assuming this type is a type variable that has a lower bound, returns the lower bound of this
   * type.
   *
   * @return the lower bound of this type, assuming it is a type variable that has a lower bound
   */
  public AbstractType getTypeVarLowerBound() {
    return create(((AnnotatedTypeVariable) getAnnotatedType()).getLowerBound(), ignoreAnnotations);
  }

  /**
   * Returns true if this type is a type variable with a lower bound.
   *
   * @return true if this type is a type variable with a lower bound
   */
  public boolean isLowerBoundTypeVariable() {
    return ((TypeVariable) getJavaType()).getLowerBound().getKind() != TypeKind.NULL;
  }

  /**
   * Returns true if this type is a parameterized type that has at least one wildcard as a type
   * argument.
   *
   * @return true if this type is a parameterized type that has at least one wildcard as a type
   *     argument
   */
  public boolean isWildcardParameterizedType() {
    return TypesUtils.isWildcardParameterized(getJavaType());
  }

  /**
   * Returns this type's type arguments, or null if this type isn't a declared type. For an inner
   * class type such as {@code Outer<String>.Inner}, the result does not include the type arguments
   * of the enclosing type; use {@link #getEnclosingType} to reach those.
   *
   * @return this type's type arguments, or null if this type isn't a declared type
   */
  public @Nullable List<AbstractType> getTypeArguments() {
    AnnotatedTypeMirror atm = getAnnotatedType();
    if (atm instanceof AnnotatedDeclaredType annotatedDeclaredType) {
      if (annotatedDeclaredType.isUnderlyingTypeRaw()) {
        return Collections.emptyList();
      }
      return create(annotatedDeclaredType.getTypeArguments(), false);
    } else {
      return null;
    }
  }

  /**
   * Returns this type's enclosing type, or null if this type is not an inner class type. (A static
   * nested class type has no enclosing type, in the sense of JLS 4.5.)
   *
   * <p>The type arguments of an inner class type do not include those of its enclosing type, so a
   * client that reasons about all the type arguments that a type contains -- as JLS 18.2.3 and
   * 18.2.4 do -- must recurse through this method as well as through {@link #getTypeArguments}.
   *
   * <p>The result ignores its primary annotations (see {@link #ignoreAnnotations}), because the
   * type hierarchy ignores the primary annotations of an enclosing type; see {@link
   * Java8InferenceContext#areMutualSubtypesIncludingEnclosingTypes}.
   *
   * @return this type's enclosing type, or null if this type is not an inner class type
   */
  public @Nullable AbstractType getEnclosingType() {
    AnnotatedTypeMirror atm = getAnnotatedType();
    if (atm instanceof AnnotatedDeclaredType annotatedDeclaredType) {
      AnnotatedDeclaredType enclosing = annotatedDeclaredType.getEnclosingType();
      if (enclosing != null) {
        return create(enclosing, true);
      }
    }
    return null;
  }

  /**
   * Returns true if the type is an unbound wildcard.
   *
   * @return true if the type is an unbound wildcard
   */
  public boolean isUnboundWildcard() {
    return TypesUtils.hasNoExplicitBound(getJavaType());
  }

  /**
   * Returns true if the type is a wildcard with an upper bound.
   *
   * @return true if the type is a wildcard with an upper bound
   */
  public boolean isUpperBoundedWildcard() {
    return TypesUtils.hasExplicitExtendsBound(getJavaType());
  }

  /**
   * Returns true if the type is a wildcard with a lower bound.
   *
   * @return true if the type is a wildcard with a lower bound
   */
  public boolean isLowerBoundedWildcard() {
    return TypesUtils.hasExplicitSuperBound(getJavaType());
  }

  /**
   * Returns the lower bound of this wildcard. Must only be called on a wildcard.
   *
   * @return the lower bound of this wildcard type
   * @throws BugInCF if this type is not a wildcard
   */
  public AbstractType getWildcardLowerBound() {
    if (getJavaType().getKind() != TypeKind.WILDCARD) {
      throw new BugInCF("getWildcardLowerBound called on non-wildcard " + this);
    }
    return create(((AnnotatedWildcardType) getAnnotatedType()).getSuperBound(), ignoreAnnotations);
  }

  /**
   * Returns the upper bound of this wildcard. Must only be called on a wildcard. If the wildcard
   * has no explicit upper bound, the returned type is the upper bound of the type variable to which
   * the wildcard is bound; see {@link AnnotatedWildcardType#getExtendsBound()}.
   *
   * @return the upper bound of this wildcard type
   * @throws BugInCF if this type is not a wildcard
   */
  public AbstractType getWildcardUpperBound() {
    if (getJavaType().getKind() != TypeKind.WILDCARD) {
      throw new BugInCF("getWildcardUpperBound called on non-wildcard " + this);
    }
    return create(
        ((AnnotatedWildcardType) getAnnotatedType()).getExtendsBound(), ignoreAnnotations);
  }

  /**
   * Returns a new type whose Java type is the erasure of this type.
   *
   * @return a new type whose Java type is the erasure of this type
   */
  public AbstractType getErased() {
    return create(getAnnotatedType().getErased(), ignoreAnnotations);
  }

  /**
   * Returns the array component type of this type, or null if one does not exist.
   *
   * @return the array component type of this type, or null if one does not exist
   */
  public @Nullable AbstractType getComponentType() {
    if (getJavaType().getKind() == TypeKind.ARRAY) {
      return create(((AnnotatedArrayType) getAnnotatedType()).getComponentType(), false);
    } else {
      return null;
    }
  }

  /**
   * Returns the primary qualifiers on this type.
   *
   * @return the primary qualifiers on this type
   */
  public abstract Set<AbstractQualifier> getQualifiers();

  /**
   * Returns {@link ConstraintSet#TRUE} if the annotations of {@code this} are a subtype of those of
   * {@code superType}, except at positions where either type's annotations are ignored (see {@link
   * IgnoredAnnotations#replaceIgnoredForSubtype}); otherwise, returns {@link
   * ConstraintSet#TRUE_ANNO_FAIL}.
   *
   * @param superType the potential supertype; the Java type of {@code this} must be a subtype of,
   *     or assignable to, that of {@code superType}
   * @return {@link ConstraintSet#TRUE} if the non-ignored annotations of {@code this} are a subtype
   *     of those of {@code superType}; otherwise {@link ConstraintSet#TRUE_ANNO_FAIL}
   */
  protected final ConstraintSet checkAnnotationSubtype(ProperType superType) {
    return checkAnnotationSubtype(superType, null);
  }

  /**
   * Returns {@link ConstraintSet#TRUE} if the annotations of {@code this} are a subtype of those of
   * {@code superType} in the qualifier hierarchy of {@code top}, or in every hierarchy if {@code
   * top} is null, except at positions where either type's annotations are ignored (see {@link
   * IgnoredAnnotations#replaceIgnoredForSubtype}); otherwise, returns {@link
   * ConstraintSet#TRUE_ANNO_FAIL}.
   *
   * @param superType a potential supertype; the Java type of {@code this} must be a subtype of, or
   *     assignable to, that of {@code superType}
   * @param top the top annotation of the hierarchy to compare, or null to compare every hierarchy
   * @return {@link ConstraintSet#TRUE} if the non-ignored annotations of {@code this} are a subtype
   *     of those of {@code superType}; otherwise {@link ConstraintSet#TRUE_ANNO_FAIL}
   */
  private ConstraintSet checkAnnotationSubtype(
      ProperType superType, @Nullable AnnotationMirror top) {
    if (IgnoredAnnotations.noAnnotationsToCompare(this, superType)) {
      return ConstraintSet.TRUE;
    }
    if (superType.getTypeKind() == TypeKind.INTERSECTION
        && (getTypeKind() == TypeKind.DECLARED || getTypeKind() == TypeKind.TYPEVAR)
        && (getOrigin() != null || superType.getOrigin() != null)) {
      ConstraintSet result = checkAnnotationSubtypeOfIntersectionBounds(superType, top);
      if (result != null) {
        return result;
      }
    }
    if (superType.getTypeKind() == TypeKind.INTERSECTION
        && getTypeKind() == TypeKind.INTERSECTION
        && (getOrigin() != null || superType.getOrigin() != null)) {
      ConstraintSet result = checkAnnotationSubtypeOfIntersectionBoundPairs(superType, top);
      if (result != null) {
        return result;
      }
    }
    if (superType.getTypeKind() == TypeKind.DECLARED
        && (getOrigin() != null || superType.getOrigin() != null)) {
      // The type hierarchy compares a type variable with a declared type by the type variable's
      // upper bound.  If that bound is an intersection and the declared type is an interface, then
      // the type hierarchy compares only the primary annotations of the intersection's bounds (see
      // DefaultTypeHierarchy#visitTypevar_Type).
      AbstractType sub = IgnoredAnnotations.upperBoundIfTypeVariable(this);
      if (sub.getTypeKind() == TypeKind.INTERSECTION && sub.isProper()) {
        boolean primaryOnly =
            getTypeKind() == TypeKind.TYPEVAR
                && ((DeclaredType) superType.getJavaType()).asElement().getKind()
                    == ElementKind.INTERFACE;
        ConstraintSet result =
            sub.checkAnnotationSubtypeOfIntersectionSubtypeBounds(superType, top, primaryOnly);
        if (result != null) {
          return result;
        }
      }
    }
    if (getTypeKind() == TypeKind.ARRAY
        && superType.getTypeKind() == TypeKind.ARRAY
        && (getOrigin() != null || superType.getOrigin() != null)) {
      ConstraintSet result = checkAnnotationSubtypeOfArrayByComponents(superType, top);
      if (result != null) {
        return result;
      }
    }
    ReplacedTypes compared =
        IgnoredAnnotations.replaceIgnoredForSubtype(
            this, superType, typeFactory, context.modelTypes);
    AnnotatedTypeMirror subATM = compared.type1();
    AnnotatedTypeMirror superATM = compared.type2();
    TypeHierarchy typeHierarchy = typeFactory.getTypeHierarchy();
    boolean isSubtype =
        top == null
            ? typeHierarchy.isSubtype(subATM, superATM)
            : typeHierarchy.isSubtypeInHierarchy(subATM, superATM, top);
    return isSubtype ? ConstraintSet.TRUE : ConstraintSet.TRUE_ANNO_FAIL;
  }

  /**
   * Returns {@link ConstraintSet#TRUE} if {@link #checkAnnotationSubtype} returns it for {@code
   * this} and each bound of the intersection type {@code superType} whose erasure is a supertype of
   * {@code this}; otherwise, returns {@link ConstraintSet#TRUE_ANNO_FAIL}. Returns null if there is
   * no such bound or if some bound of {@code superType} is not a proper type.
   *
   * <p>The type hierarchy compares a declared type or a type variable with an intersection type by
   * comparing it with each bound whose erasure is a supertype of the erasure of the declared type
   * or type variable (see {@code DefaultTypeHierarchy#visitType_Intersection}). This method is
   * stricter than the type hierarchy when {@code this} is a type variable whose upper bound is an
   * intersection type: the erasure of a type variable is the erasure of only its first bound, so
   * the type hierarchy skips each bound of {@code superType} that is a supertype of only the other
   * bounds of the type variable, but this method compares it. The positions of {@code this}
   * correspond to those of a bound only after {@code this} is viewed as the class of that bound
   * (see {@link IgnoredAnnotations#replaceIgnoredForSubtype}), and that class differs from bound to
   * bound. So this method replaces the ignored annotations separately for each bound.
   *
   * @param superType a potential supertype, an intersection type
   * @param top the top annotation of the hierarchy to compare, or null to compare every hierarchy
   * @return {@link ConstraintSet#TRUE} if the non-ignored annotations of {@code this} are a subtype
   *     of those of each bound of {@code superType} that the type hierarchy compares; {@link
   *     ConstraintSet#TRUE_ANNO_FAIL} if not; or null if there is no such bound or some bound is
   *     not a proper type
   */
  private @Nullable ConstraintSet checkAnnotationSubtypeOfIntersectionBounds(
      ProperType superType, @Nullable AnnotationMirror top) {
    List<AbstractType> bounds = superType.getIntersectionBounds();
    for (AbstractType bound : bounds) {
      if (!bound.isProper()) {
        return null;
      }
    }
    List<TypeMirror> erasures = annotatedErasures();
    boolean anyApplicable = false;
    for (AbstractType bound : bounds) {
      TypeMirror boundErasure = context.modelTypes.erasure(bound.getJavaType());
      // Test the Java type of this type, which is not erased:  the erasure of a type variable is
      // the erasure of only its first bound, which would skip the other bounds of the variable.
      boolean applicable = context.modelTypes.isSubtype(getJavaType(), boundErasure);
      if (!applicable) {
        // As in ProperType#isSubType, the TypeMirror bounds of a captured type variable can mention
        // inference variables that substitution has not replaced, so also test the erasures that
        // come from the annotated type.
        for (TypeMirror erasure : erasures) {
          if (context.modelTypes.isSubtype(erasure, boundErasure)) {
            applicable = true;
            break;
          }
        }
      }
      if (applicable) {
        anyApplicable = true;
        if (checkAnnotationSubtype((ProperType) bound, top) != ConstraintSet.TRUE) {
          return ConstraintSet.TRUE_ANNO_FAIL;
        }
      }
    }
    // If no bound applies, this method compared no annotations, so let the caller compare them.
    // That can happen when the Java type of this type is a subtype of that of `superType` only
    // after erasure (see ProperType#isSubType).
    return anyApplicable ? ConstraintSet.TRUE : null;
  }

  /**
   * Returns {@link ConstraintSet#TRUE} if {@link #checkAnnotationSubtype} returns it for each pair
   * of a bound of this intersection type and a bound of the intersection type {@code superType}
   * such that the erasure of the first is a subtype of the erasure of the second; otherwise,
   * returns {@link ConstraintSet#TRUE_ANNO_FAIL}. Returns null if there is no such pair or if some
   * bound of either type is not a proper type.
   *
   * <p>The type hierarchy compares two intersection types the same way (see {@code
   * DefaultTypeHierarchy#visitIntersection_Intersection}). {@link
   * IgnoredAnnotations#replaceIgnoredForSubtype} pairs the bounds of two intersection types by
   * index, so it pairs no bounds if the types have different numbers of bounds, and it pairs bounds
   * of different classes if the bounds are in different orders. So this method replaces the ignored
   * annotations separately for each pair of bounds.
   *
   * @param superType a potential supertype, an intersection type
   * @param top the top annotation of the hierarchy to compare, or null to compare every hierarchy
   * @return {@link ConstraintSet#TRUE} if the non-ignored annotations of each bound of this type
   *     are a subtype of those of each bound of {@code superType} that the type hierarchy compares
   *     it with; {@link ConstraintSet#TRUE_ANNO_FAIL} if not; or null if there is no such pair of
   *     bounds or some bound is not a proper type
   */
  private @Nullable ConstraintSet checkAnnotationSubtypeOfIntersectionBoundPairs(
      ProperType superType, @Nullable AnnotationMirror top) {
    List<AbstractType> subBounds = getIntersectionBounds();
    List<AbstractType> superBounds = superType.getIntersectionBounds();
    for (AbstractType bound : subBounds) {
      if (!bound.isProper()) {
        return null;
      }
    }
    for (AbstractType bound : superBounds) {
      if (!bound.isProper()) {
        return null;
      }
    }
    boolean anyApplicable = false;
    for (AbstractType subBound : subBounds) {
      for (AbstractType superBound : superBounds) {
        if (TypesUtils.isErasedSubtype(
            subBound.getJavaType(), superBound.getJavaType(), context.modelTypes)) {
          anyApplicable = true;
          if (subBound.checkAnnotationSubtype((ProperType) superBound, top) != ConstraintSet.TRUE) {
            return ConstraintSet.TRUE_ANNO_FAIL;
          }
        }
      }
    }
    // If no pair applies, this method compared no annotations, so let the caller compare them.
    return anyApplicable ? ConstraintSet.TRUE : null;
  }

  /**
   * Returns the erasures of this type, computed from its annotated type rather than its Java type:
   * if this type is a type variable whose upper bound, after following the upper bounds of type
   * variables, is an intersection type, then the erasure of each bound of that intersection type;
   * otherwise, the erasure of this type. For example, for a type variable {@code H extends
   * Holder<U> & I}, the result is {@code Holder} and {@code I}.
   *
   * @return the erasures of this type, computed from its annotated type
   */
  private List<TypeMirror> annotatedErasures() {
    AnnotatedTypeMirror atm = getAnnotatedType();
    while (atm instanceof AnnotatedTypeVariable typeVariable) {
      atm = typeVariable.getUpperBound();
    }
    if (atm instanceof AnnotatedIntersectionType intersection) {
      List<AnnotatedTypeMirror> bounds = intersection.getBounds();
      List<TypeMirror> result = new ArrayList<>(bounds.size());
      for (AnnotatedTypeMirror bound : bounds) {
        result.add(bound.getErased().getUnderlyingType());
      }
      return result;
    }
    return Collections.singletonList(atm.getErased().getUnderlyingType());
  }

  /**
   * Returns {@link ConstraintSet#TRUE} if, in each qualifier hierarchy that is compared, {@link
   * #checkAnnotationSubtype} (or, if {@code primaryOnly} is true, {@link
   * #isPrimaryAnnotationSubtype}) returns true for some bound of this intersection type whose
   * erasure is a subtype of the erasure of {@code superType}; the bound can differ from hierarchy
   * to hierarchy. Returns {@link ConstraintSet#TRUE_ANNO_FAIL} if, in some hierarchy, it returns
   * something else for each such bound. Returns null if there is no such bound or if some bound of
   * this type is not a proper type.
   *
   * <p>The type hierarchy compares an intersection type with a declared type by comparing each such
   * bound with the declared type, and succeeds in a hierarchy if any comparison in that hierarchy
   * does (see {@code DefaultTypeHierarchy#visitIntersection_Type}). {@link
   * IgnoredAnnotations#replaceIgnoredForSubtype} does not make the positions nested in an
   * intersection type correspond to those nested in a declared type, so this method calls it
   * separately for each bound.
   *
   * @param superType a potential supertype, a declared type
   * @param top the top annotation of the hierarchy to compare, or null to compare every hierarchy
   * @param primaryOnly true if only the primary annotations of each bound are compared, as the type
   *     hierarchy does when it compares a type variable with an interface type
   * @return {@link ConstraintSet#TRUE} if, in each hierarchy that is compared, the non-ignored
   *     annotations of some bound of this type that the type hierarchy compares are a subtype of
   *     those of {@code superType}; {@link ConstraintSet#TRUE_ANNO_FAIL} if not; or null if there
   *     is no such bound or some bound is not a proper type
   */
  private @Nullable ConstraintSet checkAnnotationSubtypeOfIntersectionSubtypeBounds(
      ProperType superType, @Nullable AnnotationMirror top, boolean primaryOnly) {
    List<AbstractType> bounds = getIntersectionBounds();
    for (AbstractType bound : bounds) {
      if (!bound.isProper()) {
        return null;
      }
    }
    List<AbstractType> applicable = new ArrayList<>(bounds.size());
    for (AbstractType bound : bounds) {
      if (TypesUtils.isErasedSubtype(
          bound.getJavaType(), superType.getJavaType(), context.modelTypes)) {
        applicable.add(bound);
      }
    }
    if (applicable.isEmpty()) {
      return null;
    }
    Collection<? extends AnnotationMirror> tops =
        top != null
            ? Collections.singletonList(top)
            : typeFactory.getQualifierHierarchy().getTopAnnotations();
    for (AnnotationMirror hierarchyTop : tops) {
      boolean anyPasses = false;
      for (AbstractType bound : applicable) {
        if (primaryOnly
            ? bound.isPrimaryAnnotationSubtype(superType, hierarchyTop)
            : bound.checkAnnotationSubtype(superType, hierarchyTop) == ConstraintSet.TRUE) {
          anyPasses = true;
          break;
        }
      }
      if (!anyPasses) {
        return ConstraintSet.TRUE_ANNO_FAIL;
      }
    }
    return ConstraintSet.TRUE;
  }

  /**
   * Returns the result of {@link #checkAnnotationSubtype(ProperType, AnnotationMirror)} for this
   * array type and the array type {@code superType}, computed by comparing their primary
   * annotations and then their component types, or returns null to have the caller compare the
   * array types as a whole. Returns null unless, after stripping equally many array levels from
   * both types, the component type of this type is a type variable whose upper bound is an
   * intersection type, or is an intersection type, and that of {@code superType} is a declared
   * type. Also returns null if array subtyping is invariant (see {@link
   * TypeHierarchy#hasInvariantArrayComponents}), or if a component type is not a proper type.
   *
   * <p>{@link IgnoredAnnotations#replaceIgnoredForSubtype} does not make the positions nested in
   * such an intersection type correspond to those nested in the other component type. The type
   * hierarchy compares an array's component types as it compares any other types, so comparing the
   * component types by {@link #checkAnnotationSubtype(ProperType, AnnotationMirror)} lets it
   * compare each bound separately (see {@link #checkAnnotationSubtypeOfIntersectionSubtypeBounds}).
   *
   * @param superType a potential supertype, an array type
   * @param top the top annotation of the hierarchy to compare, or null to compare every hierarchy
   * @return {@link ConstraintSet#TRUE} if the non-ignored annotations of {@code this} are a subtype
   *     of those of {@code superType}, {@link ConstraintSet#TRUE_ANNO_FAIL} if not, or null if the
   *     caller should compare the array types as a whole
   */
  private @Nullable ConstraintSet checkAnnotationSubtypeOfArrayByComponents(
      ProperType superType, @Nullable AnnotationMirror top) {
    if (typeFactory.getTypeHierarchy().hasInvariantArrayComponents()) {
      return null;
    }
    AbstractType component = getComponentType();
    AbstractType superComponent = superType.getComponentType();
    if (component == null
        || superComponent == null
        || !component.isProper()
        || !(superComponent instanceof ProperType properSuperComponent)
        || !hasIntersectionComponent(component, superComponent)) {
      return null;
    }
    Collection<? extends AnnotationMirror> tops =
        top != null
            ? Collections.singletonList(top)
            : typeFactory.getQualifierHierarchy().getTopAnnotations();
    for (AnnotationMirror hierarchyTop : tops) {
      if (!isPrimaryAnnotationSubtype(superType, hierarchyTop)
          || component.checkAnnotationSubtype(properSuperComponent, hierarchyTop)
              != ConstraintSet.TRUE) {
        return ConstraintSet.TRUE_ANNO_FAIL;
      }
    }
    return ConstraintSet.TRUE;
  }

  /**
   * Returns true if, after stripping equally many array levels from {@code component} and {@code
   * superComponent}, {@code component} is a type variable whose upper bound is an intersection
   * type, or is an intersection type, and {@code superComponent} is a declared type.
   *
   * @param component the component type of an array type
   * @param superComponent the component type of a potential supertype of that array type
   * @return true if the innermost component type of {@code component} is, or has as its upper
   *     bound, an intersection type, and that of {@code superComponent} is a declared type
   */
  private static boolean hasIntersectionComponent(
      AbstractType component, AbstractType superComponent) {
    if (component.getTypeKind() == TypeKind.ARRAY
        && superComponent.getTypeKind() == TypeKind.ARRAY) {
      AbstractType innerComponent = component.getComponentType();
      AbstractType innerSuperComponent = superComponent.getComponentType();
      return innerComponent != null
          && innerSuperComponent != null
          && hasIntersectionComponent(innerComponent, innerSuperComponent);
    }
    return superComponent.getTypeKind() == TypeKind.DECLARED
        && IgnoredAnnotations.upperBoundIfTypeVariable(component).getTypeKind()
            == TypeKind.INTERSECTION;
  }

  /**
   * Returns true if the primary annotation of {@code this} in the qualifier hierarchy of {@code
   * top} is a subtype of that of {@code superType}, where an ignored primary annotation of either
   * type does not constrain the result (see {@link IgnoredAnnotations#replaceIgnoredForSubtype}).
   * As {@code DefaultTypeHierarchy#isPrimarySubtype} does, this method requires the annotations to
   * be equivalent if both types have a qualifier parameter in that hierarchy. Neither type can be
   * missing a primary annotation in that hierarchy.
   *
   * @param superType a potential supertype; the Java type of {@code this} must be a subtype of that
   *     of {@code superType}
   * @param top the top annotation of the hierarchy to compare
   * @return true if the non-ignored primary annotation of {@code this} in the hierarchy of {@code
   *     top} is a subtype of that of {@code superType}
   */
  private boolean isPrimaryAnnotationSubtype(ProperType superType, AnnotationMirror top) {
    QualifierHierarchy qh = typeFactory.getQualifierHierarchy();
    ReplacedTypes compared =
        IgnoredAnnotations.replaceIgnoredForSubtype(
            this, superType, typeFactory, context.modelTypes);
    AnnotatedTypeMirror subATM = compared.type1();
    AnnotatedTypeMirror superATM = compared.type2();
    TypeMirror subTM = subATM.getUnderlyingType();
    TypeMirror superTM = superATM.getUnderlyingType();
    AnnotationMirror subAnno = subATM.getPrimaryAnnotationInHierarchy(top);
    AnnotationMirror superAnno = superATM.getPrimaryAnnotationInHierarchy(top);
    if (subAnno == null || superAnno == null) {
      throw new BugInCF("Missing annotation in hierarchy %s: %s or %s", top, subATM, superATM);
    }
    boolean isSubtype = qh.isSubtypeShallow(subAnno, subTM, superAnno, superTM);
    if (typeFactory.hasQualifierParameterInHierarchy(subATM, top)
        && typeFactory.hasQualifierParameterInHierarchy(superATM, top)) {
      return isSubtype && qh.isSubtypeShallow(superAnno, superTM, subAnno, subTM);
    }
    return isSubtype;
  }

  // equals and hashCode are abstract so that a subclass must implement them.  A subclass that needs
  // to compare the fields of this class can use sameInferenceProblem and inferenceProblemHashCode.
  @Override
  public abstract boolean equals(@Nullable Object o);

  @Override
  public abstract int hashCode();

  /**
   * Returns true if {@code that} belongs to the same inference problem as this type and treats
   * annotations the same way as this type does. This is a helper method for {@link #equals}; it
   * says nothing about the types themselves.
   *
   * @param that another abstract type
   * @return true if {@code that} belongs to the same inference problem as this type and treats
   *     annotations the same way as this type does
   */
  protected final boolean sameInferenceProblem(AbstractType that) {
    return ignoreAnnotations == that.ignoreAnnotations
        && context.equals(that.context)
        && typeFactory.equals(that.typeFactory);
  }

  /**
   * Returns a hash code for the fields that {@link #sameInferenceProblem} compares. This is a
   * helper method for {@link #hashCode}.
   *
   * @return a hash code for the fields that {@link #sameInferenceProblem} compares
   */
  protected final int inferenceProblemHashCode() {
    return context.inferenceProblemHashCode(ignoreAnnotations);
  }
}
