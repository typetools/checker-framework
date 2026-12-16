package org.checkerframework.framework.util.typeinference8.constraint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.TypeHierarchy;
import org.checkerframework.framework.util.typeinference8.types.AbstractQualifier;
import org.checkerframework.framework.util.typeinference8.types.AbstractType;
import org.checkerframework.framework.util.typeinference8.types.InferenceType;
import org.checkerframework.framework.util.typeinference8.types.ProperType;
import org.checkerframework.framework.util.typeinference8.types.Qualifier;
import org.checkerframework.framework.util.typeinference8.types.QualifierVar;
import org.checkerframework.framework.util.typeinference8.types.UseOfVariable;
import org.checkerframework.framework.util.typeinference8.types.Variable;
import org.checkerframework.framework.util.typeinference8.types.VariableBounds;
import org.checkerframework.framework.util.typeinference8.types.VariableBounds.BoundKind;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext;
import org.checkerframework.javacutil.AnnotationMirrorMap;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Represents a constraint between two {@link AbstractType}s. One of:
 *
 * <ul>
 *   <li>{@link Kind#TYPE_COMPATIBILITY} {@code < S -> T >}: A type S is compatible in a loose
 *       invocation context with type T.
 *   <li>{@link Kind#SUBTYPE} {@code < S <: T >}: A reference type S is a subtype of a reference
 *       type T.
 *   <li>{@link Kind#CONTAINED} {@code < S <= T >}: A type argument S is contained by a type
 *       argument T.
 *   <li>{@link Kind#TYPE_EQUALITY} {@code < S = T >}: A type S is the same as a type T, or a type
 *       argument S is the same as a type argument T.
 * </ul>
 */
public class Typing extends TypeConstraint {

  /** One of the abstract types in this constraint. {@link #T} is the other. */
  private AbstractType S;

  /**
   * Kind of constraint. One of: {@link Kind#TYPE_COMPATIBILITY}, {@link Kind#SUBTYPE}, {@link
   * Kind#CONTAINED}, or {@link Kind#TYPE_EQUALITY}.
   */
  private final Kind kind;

  /** True if this constraint is for a covariant type argument. */
  private final boolean isCovarTypeArg;

  /**
   * True if reducing this constraint should compare the qualifiers of two proper types. It is set
   * for the equality constraints that incorporating two bounds on an inference variable implies, in
   * {@code VariableBounds.getConstraintsFromParameterized}.
   */
  private final boolean qualifiersMustMatch;

  /**
   * Creates a typing constraint.
   *
   * @param parent the constraint whose reduction created this constraint, or null if no constraint
   *     did
   * @param S left-hand side type
   * @param t right-hand side type
   * @param kind the kind of constraint
   */
  public Typing(@Nullable Constraint parent, AbstractType S, AbstractType t, Kind kind) {
    this(parent, S, t, kind, false);
  }

  /**
   * Creates a typing constraint.
   *
   * @param source a string describing where this constraint came from
   * @param S left-hand side type
   * @param t right-hand side type
   * @param kind the kind of constraint
   */
  public Typing(String source, AbstractType S, AbstractType t, Kind kind) {
    this((Constraint) null, S, t, kind);
    this.source = source;
  }

  /**
   * Creates a typing constraint.
   *
   * @param parent the constraint whose reduction created this constraint, or null if no constraint
   *     did
   * @param S left-hand side type
   * @param t right-hand side type
   * @param kind the kind of constraint
   * @param covarTypeArg true if the constraint is for a covariant type argument
   */
  public Typing(
      @Nullable Constraint parent,
      AbstractType S,
      AbstractType t,
      Kind kind,
      boolean covarTypeArg) {
    this(parent, S, t, kind, covarTypeArg, false);
  }

  /**
   * Creates a typing constraint.
   *
   * @param parent the constraint whose reduction created this constraint, or null if no constraint
   *     did
   * @param S left-hand side type
   * @param t right-hand side type
   * @param kind the kind of constraint
   * @param covarTypeArg true if the constraint is for a covariant type argument
   * @param qualifiersMustMatch true if reducing this constraint should compare the qualifiers of
   *     two proper types; see {@link #qualifiersMustMatch}
   */
  public Typing(
      @Nullable Constraint parent,
      AbstractType S,
      AbstractType t,
      Kind kind,
      boolean covarTypeArg,
      boolean qualifiersMustMatch) {
    super(parent, t);
    assert S != null;
    switch (kind) {
      case TYPE_COMPATIBILITY, SUBTYPE, CONTAINED, TYPE_EQUALITY -> {} // valid kinds
      default -> throw new BugInCF("Unexpected kind: " + kind);
    }
    this.S = S;
    this.kind = kind;
    this.isCovarTypeArg = covarTypeArg;
    this.qualifiersMustMatch = qualifiersMustMatch;
  }

  /**
   * Creates a typing constraint that incorporating a bound of an inference variable implies,
   * recording how the constraint came about so that {@link TypeConstraint#constraintHistory} can
   * explain it.
   *
   * @param parent the constraint whose reduction created the bound that implies this constraint, or
   *     null if no constraint did
   * @param description how the bound gave rise to this constraint
   * @param S left-hand side type
   * @param t right-hand side type
   * @param kind the kind of constraint
   * @param qualifiersMustMatch true if reducing this constraint should compare the qualifiers of
   *     two proper types; see {@link #qualifiersMustMatch}
   */
  public Typing(
      @Nullable Constraint parent,
      String description,
      AbstractType S,
      AbstractType t,
      Kind kind,
      boolean qualifiersMustMatch) {
    this(parent, S, t, kind, false, qualifiersMustMatch);
    if (parent == null) {
      this.source = description;
    } else {
      this.derivation = description;
    }
  }

  /**
   * Returns one of the abstract types in this constraint.
   *
   * @return one of the abstract types in this constraint
   */
  public AbstractType getS() {
    return S;
  }

  @Override
  public Kind getKind() {
    return kind;
  }

  @Override
  public List<Variable> getInputVariables() {
    return Collections.emptyList();
  }

  @Override
  public List<Variable> getOutputVariables() {
    return Collections.emptyList();
  }

  @Override
  public List<Variable> getInferenceVariables() {
    // Use a LinkedHashSet because the iteration order of the result affects the result of
    // inference; see ConstraintSet#getClosedSubset.
    Set<Variable> vars = new LinkedHashSet<>();
    vars.addAll(T.getInferenceVariables());
    vars.addAll(S.getInferenceVariables());
    return new ArrayList<>(vars);
  }

  @Override
  public void applyInstantiations() {
    super.applyInstantiations();
    S = S.applyInstantiations();
  }

  @Override
  public ReductionResult reduce(Java8InferenceContext context) {

    return switch (getKind()) {
      case TYPE_COMPATIBILITY -> reduceCompatible();
      case SUBTYPE -> reduceSubtyping(context);
      case CONTAINED -> reduceContained();
      case TYPE_EQUALITY -> reduceEquality();
      default -> throw new BugInCF("Unexpected kind: " + getKind());
    };
  }

  /**
   * Returns the result of reducing this constraint, assuming it is a subtyping constraint. See JLS
   * 18.2.3.
   *
   * @param context the context
   * @return the result of reducing the constraint
   */
  private ReductionResult reduceSubtyping(Java8InferenceContext context) {
    if (S.isProper() && T.isProper()) {
      ReductionResult isSubtype = ((ProperType) S).isSubType((ProperType) T);
      if (isSubtype == ConstraintSet.TRUE) {
        return ConstraintSet.TRUE;
      } else if (((ProperType) S).isSubTypeUnchecked((ProperType) T) == ConstraintSet.TRUE) {
        return ReductionResult.UNCHECKED_CONVERSION;
      }
      return isSubtype;
    } else if (S.getTypeKind() == TypeKind.NULL) {
      if (T.isUseOfVariable()) {
        UseOfVariable tUseOf = (UseOfVariable) T;
        tUseOf.addQualifierBound(BoundKind.LOWER, S.getQualifiers());
      }
      return ConstraintSet.TRUE;
    } else if (T.getTypeKind() == TypeKind.NULL) {
      return ConstraintSet.FALSE;
    }

    if (S.isUseOfVariable() || T.isUseOfVariable()) {
      if (S.isUseOfVariable()) {
        if (T.getTypeKind() == TypeKind.TYPEVAR && T.isLowerBoundTypeVariable()) {
          ((UseOfVariable) S)
              .addBound(this, VariableBounds.BoundKind.UPPER, T.getTypeVarLowerBound());
        } else {
          ((UseOfVariable) S).addBound(this, VariableBounds.BoundKind.UPPER, T);
        }
      }
      if (T.isUseOfVariable()) {
        if (TypesUtils.isCapturedTypeVariable(S.getJavaType())) {
          ((UseOfVariable) T)
              .addBound(this, VariableBounds.BoundKind.LOWER, S.getTypeVarUpperBound());
        }
        ((UseOfVariable) T).addBound(this, VariableBounds.BoundKind.LOWER, S);
      }
      return ConstraintSet.TRUE;
    }

    return switch (T.getTypeKind()) {
      case DECLARED -> reduceSubtypeClass(context);
      case ARRAY -> reduceSubtypeArray(context);
      case WILDCARD, TYPEVAR -> reduceSubtypeTypeVariable();
      case INTERSECTION -> reduceSubtypingIntersection();
      default -> ConstraintSet.FALSE;
    };
  }

  /**
   * Returns the result of reducing this constraint, assuming it is a subtyping constraint where
   * {@code T} is a class type. See JLS 18.2.3.
   *
   * @param context the context
   * @return the result of reducing the constraint
   */
  private ReductionResult reduceSubtypeClass(Java8InferenceContext context) {
    if (T.isParameterizedType()) {
      // let A1, ..., An be the type arguments of T. Among the supertypes of S, a
      // corresponding class or interface type is identified, with type arguments B1, ...,
      // Bn. If no such type exists, the constraint reduces to false. Otherwise, the
      // constraint reduces to the following new constraints:
      // for all i (1 <= i <= n), <Bi <= Ai>.

      // JLS 4.10.2 defines the supertypes of a wildcard-parameterized type G<...> as the
      // supertypes of capture(G<...>), so a capture-converted type is one of the candidates that
      // "among the supertypes of S" offers.  javac chooses that candidate, by capture-converting
      // the subtype side of every subtyping test.  Choosing S itself instead would make the
      // containment constraints below have a wildcard on the left, which reduces to false whenever
      // Ai is not a wildcard.
      // Only a proper type is captured: in an InferenceType, an inference variable is represented
      // by the type variable it stands for, so capturing `G<? extends alpha>` would replace the
      // wildcard by a capture variable and lose alpha.
      // A raw T is skipped because this method returns UNCHECKED_CONVERSION for it below, without
      // looking at the type arguments that capture conversion would have changed.
      AbstractType capturedS =
          !T.isRaw() && S.isProper() && S.isWildcardParameterizedType() ? S.capture(context) : S;
      AbstractType sAsSuper = capturedS.asSuper(T.getJavaType());
      if (sAsSuper == null) {
        return ConstraintSet.FALSE;
      } else if (sAsSuper.isRaw() || T.isRaw()) {
        return ReductionResult.UNCHECKED_CONVERSION;
      }

      List<AbstractType> Bs = sAsSuper.getTypeArguments();
      assert Bs != null : "@AssumeAssertion(nullness): sAsSuper is a declared type";
      List<AbstractType> tTypeArgs = T.getTypeArguments();
      assert tTypeArgs != null : "@AssumeAssertion(nullness): T is a parameterized type";
      Iterator<AbstractType> As = tTypeArgs.iterator();
      List<Integer> covariantArgIndexes =
          context
              .typeFactory
              .getTypeHierarchy()
              .getCovariantArgIndexes((AnnotatedDeclaredType) T.getAnnotatedType());
      ConstraintSet set = new ConstraintSet();
      int index = 0;
      for (AbstractType b : Bs) {
        AbstractType a = As.next();
        boolean covarArg = covariantArgIndexes.contains(index);
        set.add(new Typing(this, b, a, Kind.CONTAINED, covarArg));
        index++;
      }
      // If T is an inner class type, then its enclosing type is parameterized (directly or
      // indirectly) and contributes type arguments of its own, which the loop above did not
      // handle because getTypeArguments() omits them.
      addEnclosingTypeConstraint(set, sAsSuper, T, Kind.SUBTYPE);

      return set;
    } else {
      // The constraint reduces to true if T is among the supertypes of S, and false
      // otherwise.
      return ((InferenceType) S).isSubType((ProperType) T);
    }
  }

  /**
   * If {@code lhs} and {@code rhs} are inner class types, adds to {@code set} a constraint of kind
   * {@code kind} between their enclosing types.
   *
   * <p>JLS 18.2.3 and 18.2.4 speak of "the type arguments of T", which for an inner class type such
   * as {@code Outer<String>.Inner} include the type arguments of the enclosing type. {@link
   * AbstractType#getTypeArguments} returns only a type's own type arguments, so without this method
   * a type variable that occurs only in an enclosing type would receive no bound, and the
   * qualifiers of an enclosing type argument would never be compared.
   *
   * @param set the constraint set to add to
   * @param lhs the type that is the left-hand side of the new constraint
   * @param rhs the type that is the right-hand side of the new constraint
   * @param kind the kind of the new constraint
   */
  private void addEnclosingTypeConstraint(
      ConstraintSet set, AbstractType lhs, AbstractType rhs, Kind kind) {
    AbstractType lhsEnclosing = lhs.getEnclosingType();
    AbstractType rhsEnclosing = rhs.getEnclosingType();
    if (lhsEnclosing == null || rhsEnclosing == null) {
      return;
    }
    // A constraint between two proper types has two possible purposes: to bound an inference
    // variable, which two proper types do not contain, and to compare their qualifiers, which only
    // an equality constraint that requires matching qualifiers does.  Without either purpose the
    // constraint would compare two types that inference does not govern; the type-checker compares
    // them independently of inference.
    if (lhsEnclosing.isProper()
        && rhsEnclosing.isProper()
        && !(kind == Kind.TYPE_EQUALITY && qualifiersMustMatch)) {
      return;
    }
    if (lhsEnclosing.equals(rhsEnclosing)) {
      return;
    }
    set.add(new Typing(this, lhsEnclosing, rhsEnclosing, kind, false, qualifiersMustMatch));
  }

  /**
   * Returns the result of reducing this constraint, assuming it is a subtyping constraint where
   * {@code T} is an array type. See JLS 18.2.3.
   *
   * <p>If array subtyping is invariant (see {@link TypeHierarchy#hasInvariantArrayComponents}), the
   * component types of the two arrays must be equal in the qualifier hierarchy, not merely
   * subtypes. The subtype constraint between the component types relates their qualifiers in one
   * direction, so this method also adds qualifier constraints and qualifier bounds that relate them
   * in the other direction; see {@link #addInvariantQualifierConstraints}.
   *
   * @param context an inference context
   * @return the result of reducing the constraint
   */
  private ReductionResult reduceSubtypeArray(Java8InferenceContext context) {
    AbstractType msArrayType = S.getMostSpecificArrayType();
    if (msArrayType == null) {
      return ConstraintSet.FALSE;
    }
    if (msArrayType.isPrimitiveArray() && T.isPrimitiveArray()) {
      return ConstraintSet.TRUE;
    } else {
      AbstractType sComponentType = msArrayType.getComponentType();
      assert sComponentType != null : "@AssumeAssertion(nullness): msArrayType is an array type";
      AbstractType tComponentType = T.getComponentType();
      assert tComponentType != null : "@AssumeAssertion(nullness): T is an array type";
      Typing componentSubtype = new Typing(this, sComponentType, tComponentType, Kind.SUBTYPE);
      if (!context.typeFactory.getTypeHierarchy().hasInvariantArrayComponents()) {
        return componentSubtype;
      }
      ConstraintSet constraintSet = new ConstraintSet();
      constraintSet.add(componentSubtype);
      addInvariantQualifierConstraints(constraintSet, sComponentType, tComponentType, context);
      return constraintSet;
    }
  }

  /**
   * Adds qualifier bounds and qualifier constraints that require the qualifiers of {@code sup} to
   * be subtypes of those of {@code sub}, where {@code sub} and {@code sup} are the component types
   * of two arrays. If both are parameterized types, also does so for the upper bounds of each pair
   * of corresponding type arguments that are wildcards. Together with the subtype constraint {@code
   * sub <: sup}, which relates the qualifiers in the other direction, this requires the qualifiers
   * to be equal.
   *
   * <p>This method adds nothing for the other parts of the component types:
   *
   * <ul>
   *   <li>The subtype constraint {@code sub <: sup} reduces to an equality constraint, rather than
   *       a subtype constraint, between type arguments that are not wildcards.
   *   <li>The subtype constraint {@code sub <: sup} reduces to a subtype constraint between nested
   *       arrays, for which {@link #reduceSubtypeArray} calls this method.
   *   <li>The type hierarchy ignores the lower bounds of wildcards, and the type arguments of the
   *       upper bounds of wildcards, when it compares two types for equality.
   * </ul>
   *
   * @param set the constraint set to add to
   * @param sub a type whose Java type is a subtype of that of {@code sup}
   * @param sup a type whose Java type is a supertype of that of {@code sub}
   * @param context the context
   */
  private static void addInvariantQualifierConstraints(
      ConstraintSet set, AbstractType sub, AbstractType sup, Java8InferenceContext context) {
    addReverseQualifierConstraints(set, sub, sup, Collections.emptySet(), context);

    if (sub.ignoreAnnotations
        || sup.ignoreAnnotations
        || mightHaveIgnoredPositions(sub)
        || mightHaveIgnoredPositions(sup)
        || sup.getTypeKind() != TypeKind.DECLARED
        || sub.getTypeKind() != TypeKind.DECLARED
        || !sup.isParameterizedType()
        || sup.isRaw()) {
      return;
    }
    AbstractType subAsSuper = sub.asSuper(sup.getJavaType());
    if (subAsSuper == null || subAsSuper.isRaw()) {
      return;
    }
    List<AbstractType> subTypeArgs = subAsSuper.getTypeArguments();
    List<AbstractType> supTypeArgs = sup.getTypeArguments();
    List<ProperType> typeParameterBounds = sup.getTypeParameterBounds();
    if (subTypeArgs == null
        || supTypeArgs == null
        || typeParameterBounds == null
        || subTypeArgs.size() != supTypeArgs.size()
        || typeParameterBounds.size() != supTypeArgs.size()) {
      return;
    }
    for (int i = 0; i < supTypeArgs.size(); i++) {
      AbstractType subArg = subTypeArgs.get(i);
      AbstractType supArg = supTypeArgs.get(i);
      // The type hierarchy compares two wildcards for equality by the erasures of their captured
      // upper bounds (see StructuralEqualityComparer#visitDeclared_Declared).  The captured upper
      // bound of a lower-bounded wildcard is the bound of its type parameter.
      if (subArg.getTypeKind() == TypeKind.WILDCARD
          && supArg.getTypeKind() == TypeKind.WILDCARD
          && !subArg.isLowerBoundedWildcard()
          && !supArg.isLowerBoundedWildcard()) {
        addReverseQualifierConstraints(
            set,
            subArg.getWildcardUpperBound(),
            supArg.getWildcardUpperBound(),
            AbstractQualifier.removeUnsolvedPolymorphic(typeParameterBounds.get(i).getQualifiers()),
            context);
      }
    }
  }

  /**
   * Adds qualifier bounds and qualifier constraints that require the primary qualifiers of {@code
   * sup} to be subtypes of those of {@code sub}:
   *
   * <ul>
   *   <li>If {@code sub} is a use of a variable, adds the qualifiers of {@code sup} to the variable
   *       as a lower qualifier bound.
   *   <li>If {@code sup} is a use of a variable, adds the qualifiers of {@code sub} to the variable
   *       as an upper qualifier bound.
   *   <li>If neither is a use of a variable, adds to {@code set} a {@link Kind#QUALIFIER_SUBTYPE}
   *       constraint between each two qualifiers in the same hierarchy of which at least one is a
   *       {@link QualifierVar}.
   * </ul>
   *
   * A qualifier bound is added only if the use has no primary annotation (see {@link
   * UseOfVariable#addQualifierBound}). This method adds nothing if {@code sub} or {@code sup}
   * ignores annotations.
   *
   * @param set the constraint set to add to
   * @param sub a type whose Java type is a subtype of that of {@code sup}
   * @param sup a type whose Java type is a supertype of that of {@code sub}
   * @param declaredBound if {@code sub} and {@code sup} are the upper bounds of two wildcards, the
   *     primary qualifiers of the declared bound of the corresponding type parameter, with which
   *     capture conversion combines their primary qualifiers by greatest lower bound; otherwise,
   *     the empty set
   * @param context the context
   */
  private static void addReverseQualifierConstraints(
      ConstraintSet set,
      AbstractType sub,
      AbstractType sup,
      Set<? extends AbstractQualifier> declaredBound,
      Java8InferenceContext context) {
    // This method relates qualifiers rather than adding the constraint `sup <: sub`, because that
    // constraint reduces to false when the Java type of `sup` is a strict supertype of that of
    // `sub`, as `Number` is of `Integer`.

    // TODO: A use of a variable without a primary annotation, and a type variable without a
    // primary annotation, have no qualifiers.  If one of the two types is such a use and the other
    // is a type variable without a primary annotation or another such use, then this method
    // relates nothing.  The subtype constraint `sub <: sup` relates their qualifiers in one
    // direction only, so inference can choose qualifiers for the two that differ, as
    // -AinvariantArrays forbids.  Fixing this requires a qualifier bound that relates a variable to
    // another variable or to a type variable, rather than to a set of qualifiers.

    if (sub.ignoreAnnotations || sup.ignoreAnnotations) {
      return;
    }
    // The requirement is glb(sup, declaredBound) <: glb(sub, declaredBound), which is equivalent to
    // glb(sup, declaredBound) <: sub.  If inference does not yet know the qualifier of sup, then
    // this method cannot compute the greatest lower bound.  In that case, this method relates sup
    // to sub only in a hierarchy where declaredBound is top, so that the greatest lower bound is
    // sup.  In another hierarchy, requiring sup <: sub would be too strong:  it would reject a
    // valid sup that is incomparable to declaredBound.  Omitting the requirement does not hide an
    // error, because the type-checker compares the captured upper bounds after inference.
    Set<? extends AbstractQualifier> subQualifiers =
        AbstractQualifier.removeUnsolvedPolymorphic(sub.getQualifiers());
    Set<? extends AbstractQualifier> supQualifiers =
        glbWithDeclaredBound(
            AbstractQualifier.removeUnsolvedPolymorphic(sup.getQualifiers()),
            declaredBound,
            context);
    if (sub.isUseOfVariable()) {
      ((UseOfVariable) sub).addQualifierBound(BoundKind.LOWER, supQualifiers);
    }
    if (sup.isUseOfVariable()) {
      ((UseOfVariable) sup)
          .addQualifierBound(
              BoundKind.UPPER,
              removeIfDeclaredBoundIsNotTop(subQualifiers, declaredBound, context));
    }
    if (sub.isUseOfVariable() || sup.isUseOfVariable()) {
      return;
    }
    // Do not relate two concrete qualifiers.  Whether they match does not depend on the type
    // arguments that are inferred.  The type-checker compares them and issues a more informative
    // error message than inference could; see Expression#reduceProperType.
    for (AbstractQualifier supQualifier : supQualifiers) {
      for (AbstractQualifier subQualifier : subQualifiers) {
        if ((supQualifier instanceof QualifierVar || subQualifier instanceof QualifierVar)
            && supQualifier.sameHierarchy(subQualifier)
            && !supQualifier.equals(subQualifier)) {
          set.add(new QualifierTyping(supQualifier, subQualifier, Kind.QUALIFIER_SUBTYPE));
        }
      }
    }
  }

  /**
   * Returns the annotation of the qualifier in {@code declaredBound} that is in the same hierarchy
   * as {@code qual}, or null if {@code declaredBound} contains no such concrete qualifier.
   *
   * @param qual a qualifier
   * @param declaredBound the primary qualifiers of a declared bound of a type parameter
   * @return the annotation of the concrete qualifier in {@code declaredBound} in the same hierarchy
   *     as {@code qual}, or null if there is none
   */
  private static @Nullable AnnotationMirror declaredBoundAnnotation(
      AbstractQualifier qual, Set<? extends AbstractQualifier> declaredBound) {
    for (AbstractQualifier d : declaredBound) {
      if (d instanceof Qualifier dQual && d.sameHierarchy(qual)) {
        return dQual.getAnnotation();
      }
    }
    return null;
  }

  /**
   * Returns the qualifiers that result from combining each qualifier in {@code quals} with the
   * qualifier in {@code declaredBound} in the same hierarchy by greatest lower bound, as capture
   * conversion does to the upper bound of a wildcard.
   *
   * <p>The result contains unchanged each qualifier that has no counterpart in {@code
   * declaredBound}. The result omits each {@link QualifierVar} whose counterpart is not the top
   * qualifier, because the greatest lower bound depends on the instantiation of the {@link
   * QualifierVar}.
   *
   * @param quals a set of qualifiers
   * @param declaredBound the primary qualifiers of a declared bound of a type parameter, or the
   *     empty set
   * @param context the context
   * @return the greatest lower bounds of {@code quals} and {@code declaredBound}
   */
  private static Set<? extends AbstractQualifier> glbWithDeclaredBound(
      Set<? extends AbstractQualifier> quals,
      Set<? extends AbstractQualifier> declaredBound,
      Java8InferenceContext context) {
    if (declaredBound.isEmpty()) {
      return quals;
    }
    QualifierHierarchy qualHierarchy = context.typeFactory.getQualifierHierarchy();
    Set<AbstractQualifier> result = new LinkedHashSet<>();
    AnnotationMirrorSet glbs = new AnnotationMirrorSet();
    for (AbstractQualifier qual : quals) {
      AnnotationMirror boundAnno = declaredBoundAnnotation(qual, declaredBound);
      if (boundAnno == null || qualHierarchy.isTop(boundAnno)) {
        result.add(qual);
      } else if (qual instanceof Qualifier concreteQual) {
        AnnotationMirror glb =
            qualHierarchy.greatestLowerBoundQualifiersOnly(concreteQual.getAnnotation(), boundAnno);
        assert glb != null : "@AssumeAssertion(nullness): the qualifiers are in the same hierarchy";
        glbs.add(glb);
      }
    }
    result.addAll(AbstractQualifier.create(glbs, new AnnotationMirrorMap<>(), context));
    return result;
  }

  /**
   * Returns the qualifiers in {@code quals} other than each one whose counterpart in {@code
   * declaredBound}, which is the qualifier in the same hierarchy, is not the top qualifier.
   *
   * @param quals a set of qualifiers
   * @param declaredBound the primary qualifiers of a declared bound of a type parameter, or the
   *     empty set
   * @param context the context
   * @return the qualifiers in {@code quals} whose counterpart in {@code declaredBound} is top or
   *     does not exist
   */
  private static Set<? extends AbstractQualifier> removeIfDeclaredBoundIsNotTop(
      Set<? extends AbstractQualifier> quals,
      Set<? extends AbstractQualifier> declaredBound,
      Java8InferenceContext context) {
    if (declaredBound.isEmpty()) {
      return quals;
    }
    QualifierHierarchy qualHierarchy = context.typeFactory.getQualifierHierarchy();
    Set<AbstractQualifier> result = new LinkedHashSet<>();
    for (AbstractQualifier qual : quals) {
      AnnotationMirror boundAnno = declaredBoundAnnotation(qual, declaredBound);
      if (boundAnno == null || qualHierarchy.isTop(boundAnno)) {
        result.add(qual);
      }
    }
    return result;
  }

  /**
   * Returns true if {@code type} is a proper type that inference made by applying at least one
   * instantiation that ignores annotations (see {@link ProperType#getOriginVariables}). Inference
   * ignores the annotations at some positions of such a type, such as a type argument that replaced
   * a use of a variable.
   *
   * @param type a type
   * @return true if inference might ignore the annotations at some position of {@code type}
   */
  private static boolean mightHaveIgnoredPositions(AbstractType type) {
    return type instanceof ProperType properType && !properType.getOriginVariables().isEmpty();
  }

  /**
   * Returns the result of reducing this constraint, assuming it is a subtyping constraint where
   * {@code T} is a type variable. See JLS 18.2.3.
   *
   * @return the result of reducing the constraint
   */
  private ReductionResult reduceSubtypeTypeVariable() {
    if (S.getTypeKind() == TypeKind.INTERSECTION) {
      return ConstraintSet.TRUE;
    } else if (T.getTypeKind() == TypeKind.TYPEVAR && T.isLowerBoundTypeVariable()) {
      return new Typing(this, S, T.getTypeVarLowerBound(), Kind.SUBTYPE);
    } else if (T.getTypeKind() == TypeKind.WILDCARD && T.isLowerBoundedWildcard()) {
      return new Typing(this, S, T.getWildcardLowerBound(), Kind.SUBTYPE);
    } else {
      return ConstraintSet.FALSE;
    }
  }

  /**
   * Returns the result of reducing this constraint, assuming it is a subtyping constraint where
   * {@code T} is an intersection type. See JLS 18.2.3.
   *
   * @return the result of reducing the constraint
   */
  private ReductionResult reduceSubtypingIntersection() {
    ConstraintSet constraintSet = new ConstraintSet();
    for (AbstractType bound : T.getIntersectionBounds()) {
      constraintSet.add(new Typing(this, S, bound, Kind.SUBTYPE));
    }
    return constraintSet;
  }

  /**
   * Returns the result of reducing this constraint, assuming it is a containment constraint. See
   * JLS 18.2.3.
   *
   * @return the result of reducing the constraint
   */
  private ReductionResult reduceContained() {
    if (T.getTypeKind() != TypeKind.WILDCARD) {
      if (S.getTypeKind() == TypeKind.WILDCARD) {
        return ConstraintSet.FALSE;
      }
      // This code is incorrect because the Java types must be equal, but the qualifiers can
      // be covariant.
      // if (isCovarTypeArg) {
      // return new Typing(this, S, T, Kind.SUBTYPE);
      // }
      // However, this causes new false positives.  For example,
      // checker/tests/tainting/CovariantError.java
      // TODO: (#7708) Need to mark this bound as equal for java types, but subtype for qualifiers.
      // isCovarTypeArg is ignored when reducing this constraint.
      return new Typing(this, S, T, Kind.TYPE_EQUALITY, isCovarTypeArg);

    } else if (T.isUnboundWildcard()) {
      return ConstraintSet.TRUE;
    } else if (T.isUpperBoundedWildcard()) {
      AbstractType bound = T.getWildcardUpperBound();
      if (S.getTypeKind() == TypeKind.WILDCARD) {
        if (S.isUnboundWildcard() || S.isUpperBoundedWildcard()) {
          return new Typing(this, S.getWildcardUpperBound(), bound, Kind.SUBTYPE);
        } else {
          return new Typing(this, S.getWildcardLowerBound(), bound, Kind.TYPE_EQUALITY);
        }
      } else {
        return new Typing(this, S, bound, Kind.SUBTYPE);
      }
    } else { // T is lower bounded wildcard
      AbstractType tPrime = T.getWildcardLowerBound();
      if (S.getTypeKind() != TypeKind.WILDCARD) {
        return new Typing(this, tPrime, S, Kind.SUBTYPE);
      } else if (S.isLowerBoundedWildcard()) {
        return new Typing(this, tPrime, S.getWildcardLowerBound(), Kind.SUBTYPE);
      } else {
        return ConstraintSet.FALSE;
      }
    }
  }

  /**
   * Returns the result of reducing this constraint, assuming it is a type compatibility constraint.
   * See JLS 18.2.2.
   *
   * @return the result of reducing the constraint
   */
  private ReductionResult reduceCompatible() {
    if (T.isProper() && S.isProper()) {
      // the constraint reduces to true if S is compatible in a loose invocation context
      // with T (5.3), and false otherwise.
      ReductionResult r = ((ProperType) S).isSubTypeUnchecked((ProperType) T);
      if (ConstraintSet.TRUE == r) {
        // Whether unchecked conversion is necessary determines whether the return type of an
        // invocation type is erased (JLS 15.12.2.6).
        return ((ProperType) S).needsUncheckedConversionTo((ProperType) T)
            ? ReductionResult.UNCHECKED_CONVERSION
            : ConstraintSet.TRUE;
      }
      return ((ProperType) S).isAssignable((ProperType) T);
    } else if (S.isProper() && S.getTypeKind().isPrimitive()) {
      return new Typing(this, ((ProperType) S).boxType(), T, Kind.TYPE_COMPATIBILITY);
    } else if (T.isProper() && T.getTypeKind().isPrimitive()) {
      return new Typing(this, S, ((ProperType) T).boxType(), Kind.TYPE_EQUALITY);
    } else if (T.isParameterizedType() && !S.isUseOfVariable()) {
      // Otherwise, if T is a parameterized type of the form G<T1, ..., Tn>,
      // and there exists no type of the form G<...> that is a supertype of S,
      // but the raw type G is a supertype of S, then the constraint reduces to true.
      AbstractType superS = S.asSuper(T.getJavaType());
      if (superS != null && superS.isRaw()) {
        return ReductionResult.UNCHECKED_CONVERSION;
      }
    } else if (T.getTypeKind() == TypeKind.ARRAY) {
      AbstractType tComponentType = T.getComponentType();
      assert tComponentType != null : "@AssumeAssertion(nullness): T is an array type";
      if (tComponentType.isParameterizedType()) {
        AbstractType superS = S.asSuper(T.getJavaType());
        if (superS != null) {
          AbstractType superSComponentType = superS.getComponentType();
          assert superSComponentType != null
              : "@AssumeAssertion(nullness): superS is a supertype of S that is an array type";
          if (superSComponentType.isRaw()) {
            return ReductionResult.UNCHECKED_CONVERSION;
          }
        }
      }
    }

    return new Typing(this, S, T, Kind.SUBTYPE);
  }

  /**
   * Returns the result of reducing this constraint, assuming it is an equality constraint. See JLS
   * 18.2.4.
   *
   * @return the result of reducing the constraint
   */
  private ReductionResult reduceEquality() {
    if (S.isProper()) {
      if (T.isProper()
          && S.getTypeKind() != TypeKind.WILDCARD
          && T.getTypeKind() != TypeKind.WILDCARD) {
        // If S and T are proper types, the constraint reduces to true if S is the same
        // as T (4.3.4), and false otherwise.  javac has already checked that the Java types
        // are the same, so only the qualifiers remain to be checked, and they are checked only
        // for a constraint that an inference variable's bounds imply.
        //
        // Neither type may be a wildcard, because a wildcard's qualifiers are on its bounds,
        // which an uncaptured wildcard does not expose to the type hierarchy.  Excluding both
        // sides sends a constraint between two wildcards to the wildcard branch at the end of
        // this method, which reduces it to a constraint between their bounds, and keeps
        // ProperType#checkAnnotationEquality from being passed a wildcard.  A wildcard on one
        // side and a type on the other means that the two Java types differ, which javac
        // rejects before this code runs; such a constraint deliberately reduces to false.
        return qualifiersMustMatch
            ? ((ProperType) S).checkAnnotationEquality((ProperType) T)
            : ConstraintSet.TRUE;
      }
      ProperType sProper = (ProperType) S;
      if (sProper.getTypeKind() == TypeKind.NULL || sProper.getTypeKind().isPrimitive()) {
        // if S or T is the null type, the constraint reduces to false.
        return ConstraintSet.FALSE;
      }
    } else if (T.isProper()) {
      ProperType tProper = (ProperType) T;
      if (tProper.getTypeKind() == TypeKind.NULL || tProper.getTypeKind().isPrimitive()) {
        // if S or T is the null type, the constraint reduces to false.
        return ConstraintSet.FALSE;
      }
    }

    if (S.isUseOfVariable() || T.isUseOfVariable()) {
      if (S.isUseOfVariable()) {
        ((UseOfVariable) S).addBound(this, VariableBounds.BoundKind.EQUAL, T);
      }
      if (T.isUseOfVariable()) {
        ((UseOfVariable) T).addBound(this, VariableBounds.BoundKind.EQUAL, S);
      }
      return ConstraintSet.TRUE;
    }

    List<AbstractType> sTypeArgs = S.getTypeArguments();
    List<AbstractType> tTypeArgs = T.getTypeArguments();
    if (sTypeArgs != null && tTypeArgs != null && sTypeArgs.size() == tTypeArgs.size()) {
      // Assume if both have type arguments, then S and T are class or interface types with
      // the same erasure

      // If these types must have the same qualifiers, then so must their type arguments, at a
      // covariant type argument as well: `@Covariant` relaxes subtyping, not equality, and two
      // parameterizations that differ at a covariant type argument are different types.  The
      // exemption for a covariant type argument belongs to
      // VariableBounds#getConstraintsFromParameterized, where the two types are supertypes of one
      // type rather than the two sides of an equality.

      ConstraintSet constraintSet = new ConstraintSet();
      if (qualifiersMustMatch && !S.ignoreAnnotations && !T.ignoreAnnotations) {
        QualifierTyping.addQualifierConstraints(
            constraintSet,
            AbstractQualifier.removeUnsolvedPolymorphic(S.getQualifiers()),
            AbstractQualifier.removeUnsolvedPolymorphic(T.getQualifiers()),
            Kind.QUALIFIER_EQUALITY);
      }
      for (int i = 0; i < tTypeArgs.size(); i++) {
        // The constraint between two equal type arguments reduces to true (JLS 18.2.4), so do
        // not create it.
        if (!tTypeArgs.get(i).equals(sTypeArgs.get(i))) {
          constraintSet.add(
              new Typing(
                  this,
                  tTypeArgs.get(i),
                  sTypeArgs.get(i),
                  Kind.TYPE_EQUALITY,
                  false,
                  qualifiersMustMatch));
        }
      }
      // An inner class type's own type arguments are not all of the type arguments it contains;
      // its enclosing type contributes more, which getTypeArguments() omits.
      addEnclosingTypeConstraint(constraintSet, T, S, Kind.TYPE_EQUALITY);
      return constraintSet;
    }

    AbstractType sComponentType = S.getComponentType();
    AbstractType tComponentType = T.getComponentType();
    if (sComponentType != null && tComponentType != null) {
      ConstraintSet constraintSet = new ConstraintSet();
      if (qualifiersMustMatch && !S.ignoreAnnotations && !T.ignoreAnnotations) {
        QualifierTyping.addQualifierConstraints(
            constraintSet,
            AbstractQualifier.removeUnsolvedPolymorphic(S.getQualifiers()),
            AbstractQualifier.removeUnsolvedPolymorphic(T.getQualifiers()),
            Kind.QUALIFIER_EQUALITY);
      }
      constraintSet.add(
          new Typing(
              this,
              sComponentType,
              tComponentType,
              Kind.TYPE_EQUALITY,
              false,
              qualifiersMustMatch));
      return constraintSet;
    }

    if (S.getTypeKind() == TypeKind.TYPEVAR && T.getTypeKind() == TypeKind.TYPEVAR && S.equals(T)) {
      // If S and T are the same type variable, the constraint reduces to true.
      return ConstraintSet.TRUE;
    }

    if (T.getTypeKind() == TypeKind.WILDCARD && S.getTypeKind() == TypeKind.WILDCARD) {
      if (T.isUnboundWildcard() && S.isUnboundWildcard()) {
        return ConstraintSet.TRUE;
      } else if (!S.isLowerBoundedWildcard() && !T.isLowerBoundedWildcard()) {
        return new Typing(
            this,
            S.getWildcardUpperBound(),
            T.getWildcardUpperBound(),
            Kind.TYPE_EQUALITY,
            false,
            qualifiersMustMatch);
      } else if (T.isLowerBoundedWildcard() && S.isLowerBoundedWildcard()) {
        return new Typing(
            this,
            T.getWildcardLowerBound(),
            S.getWildcardLowerBound(),
            Kind.TYPE_EQUALITY,
            false,
            qualifiersMustMatch);
      }
    }
    return ConstraintSet.FALSE;
  }

  @Override
  public String toString() {
    return switch (kind) {
      case TYPE_COMPATIBILITY -> S + " -> " + T;
      case SUBTYPE -> S + " <: " + T;
      case CONTAINED -> S + " <= " + T;
      case TYPE_EQUALITY -> S + " = " + T;
      default -> {
        assert false;
        yield super.toString();
      }
    };
  }

  @Override
  public boolean equals(@Nullable Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    if (!super.equals(o)) {
      return false;
    }

    Typing typing = (Typing) o;

    return S.equals(typing.S)
        && kind == typing.kind
        && qualifiersMustMatch == typing.qualifiersMustMatch;
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), S, kind, qualifiersMustMatch);
  }
}
