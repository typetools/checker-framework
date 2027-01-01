package org.checkerframework.framework.util.typeinference8.types;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.util.typeinference8.constraint.Constraint;
import org.checkerframework.framework.util.typeinference8.constraint.Constraint.Kind;
import org.checkerframework.framework.util.typeinference8.constraint.ConstraintSet;
import org.checkerframework.framework.util.typeinference8.constraint.QualifierTyping;
import org.checkerframework.framework.util.typeinference8.constraint.TypeConstraint;
import org.checkerframework.framework.util.typeinference8.constraint.Typing;
import org.checkerframework.framework.util.typeinference8.types.InferenceFactory.ParameterizedSupers;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/** Data structure that stores the bounds of a variable. */
public class VariableBounds {

  /** Kind of bound. */
  public enum BoundKind {
    /** {@code other type <: this } */
    LOWER,
    /** {@code this <: other type } */
    UPPER,
    /** {@code this = other type } */
    EQUAL
  }

  /** The variable whose bounds this class represents. */
  private final Variable variable;

  /** The context. */
  private final Java8InferenceContext context;

  /**
   * The current instantiation of this variable, or null if it has none. It is set from one of this
   * variable's proper {@code EQUAL} bounds, or from the result of applying instantiations to that
   * bound. It can be replaced during inference, for example by a later equal bound, or cleared by
   * {@link #restore}.
   */
  private @Nullable ProperType instantiation = null;

  /**
   * The source of the stamps stored in {@link #lastInstantiationChange}. It only increases, so a
   * later change of any variable's instantiation gets a larger stamp than every earlier change.
   */
  private static final AtomicLong instantiationChangeCounter = new AtomicLong();

  /**
   * A stamp that records when {@link #instantiation} last changed, by being set to a different type
   * or cleared, or 0 if it has never changed; see {@link #getLastInstantiationChange}.
   *
   * <p>A {@link ProperType} with an origin takes the maximum of this stamp over the variables that
   * its origin depends on (see {@link ProperType#instantiationVersion}), and applies instantiations
   * to its origin again only when the maximum differs from the maximum when it was last up to date;
   * see {@link ProperType#applyInstantiations}. So the stamp is updated only when the instantiation
   * actually changes: setting an instantiation equal to the current one leaves the stamp unchanged,
   * so that instantiations are not applied again needlessly to types whose origins depend on this
   * variable.
   */
  private long lastInstantiationChange = 0;

  /**
   * Bounds on this variable. Stored as a map from kind of bound (upper, lower, equal) to a set of
   * {@link AbstractType}s.
   */
  public final EnumMap<BoundKind, Set<AbstractType>> bounds = new EnumMap<>(BoundKind.class);

  /**
   * Qualifier bounds on this variable. Stored as a map from kind of bound (upper, lower, equal) to
   * a set of {@link AbstractQualifier}s. A qualifier bound is a bound on the primary annotation of
   * this variable.
   */
  public final EnumMap<BoundKind, Set<AbstractQualifier>> qualifierBounds =
      new EnumMap<>(BoundKind.class);

  /**
   * The bounds, by kind, that {@link #applyInstantiationsToBounds} has removed from {@link #bounds}
   * because it replaced them by the result of applying instantiations to them. Each of them
   * contains an inference variable.
   *
   * <p>Such a bound has already been incorporated, so if it is added again, {@link #addBound} does
   * not treat it as a new bound. Otherwise, incorporation might not terminate. For example, suppose
   * that each two of the instantiated variables A, B, and C are equal. The bounds {@code A = B} and
   * {@code A = C} imply the constraint {@code B = C}, whose reduction gives B the bound {@code B =
   * C}. That bound and {@code B = A} imply {@code C = A}, and so forth. {@link
   * #applyInstantiationsToBounds} replaces each such bound by a proper type, so {@link #bounds}
   * does not show that the bound was ever added.
   */
  private final EnumMap<BoundKind, Set<AbstractType>> replacedBounds =
      new EnumMap<>(BoundKind.class);

  /** Constraints implied by complementary pairs of bounds found during incorporation. */
  public final ConstraintSet constraints = new ConstraintSet();

  /**
   * The supertypes of an enum class {@code E} whose type argument {@code E} bears a qualifier
   * copied from {@code E} itself; see {@link #isSelfReferentialTypeArgument}.
   */
  private static final Set<String> ENUM_SELF_PARAMETERIZED =
      new HashSet<>(Arrays.asList("java.lang.Enum", "java.lang.Comparable"));

  /** True if this variable has a throws bound. */
  private boolean hasThrowsBound = false;

  /**
   * Bounds saved by {@link #save}, for use in the event that the first attempt at resolution fails;
   * null if {@link #save} has not been called.
   */
  private @Nullable EnumMap<BoundKind, LinkedHashSet<AbstractType>> savedBounds = null;

  /**
   * Qualifier bounds saved by {@link #save}, for use in the event that the first attempt at
   * resolution fails; null if {@link #save} has not been called.
   */
  private @Nullable EnumMap<BoundKind, LinkedHashSet<AbstractQualifier>> savedQualifierBounds =
      null;

  /**
   * Creates bounds for {@code variable}.
   *
   * @param variable a variable
   * @param context the context
   */
  public VariableBounds(Variable variable, Java8InferenceContext context) {
    this.variable = variable;
    this.context = context;
    bounds.put(BoundKind.EQUAL, new LinkedHashSet<>());
    bounds.put(BoundKind.UPPER, new LinkedHashSet<>());
    bounds.put(BoundKind.LOWER, new LinkedHashSet<>());

    qualifierBounds.put(BoundKind.EQUAL, new LinkedHashSet<>());
    qualifierBounds.put(BoundKind.UPPER, new LinkedHashSet<>());
    qualifierBounds.put(BoundKind.LOWER, new LinkedHashSet<>());

    replacedBounds.put(BoundKind.EQUAL, new HashSet<>());
    replacedBounds.put(BoundKind.UPPER, new HashSet<>());
    replacedBounds.put(BoundKind.LOWER, new HashSet<>());
  }

  /**
   * Returns the value to which {@code map} maps {@code kind}.
   *
   * @param <V> the type of the values in {@code map}
   * @param map a map with a value for every {@link BoundKind}
   * @param kind a kind of bound
   * @return the value to which {@code map} maps {@code kind}
   */
  @SuppressWarnings("nullness:return") // every map passed here has a value for every BoundKind
  static <V> V getOfKind(EnumMap<BoundKind, V> map, BoundKind kind) {
    return map.get(kind);
  }

  /**
   * Returns the bounds of kind {@code kind} on this variable.
   *
   * @param kind a kind of bound
   * @return the bounds of kind {@code kind} on this variable
   */
  public Set<AbstractType> getBoundsOfKind(BoundKind kind) {
    return getOfKind(bounds, kind);
  }

  /**
   * Returns the qualifier bounds of kind {@code kind} on this variable.
   *
   * @param kind a kind of bound
   * @return the qualifier bounds of kind {@code kind} on this variable
   */
  public Set<AbstractQualifier> getQualifierBoundsOfKind(BoundKind kind) {
    return getOfKind(qualifierBounds, kind);
  }

  /** Saves the current bounds, in case the first attempt at resolution fails. */
  public void save() {
    EnumMap<BoundKind, LinkedHashSet<AbstractType>> newSavedBounds = new EnumMap<>(BoundKind.class);
    EnumMap<BoundKind, LinkedHashSet<AbstractQualifier>> newSavedQualifierBounds =
        new EnumMap<>(BoundKind.class);
    for (BoundKind kind : BoundKind.values()) {
      newSavedBounds.put(kind, new LinkedHashSet<>(getBoundsOfKind(kind)));
      newSavedQualifierBounds.put(kind, new LinkedHashSet<>(getQualifierBoundsOfKind(kind)));
    }
    savedBounds = newSavedBounds;
    savedQualifierBounds = newSavedQualifierBounds;
  }

  /**
   * Restores the bounds to the state previously saved. This method is called if the first attempt
   * at resolution fails.
   */
  public void restore() {
    EnumMap<BoundKind, LinkedHashSet<AbstractType>> savedBounds = this.savedBounds;
    EnumMap<BoundKind, LinkedHashSet<AbstractQualifier>> savedQualifierBounds =
        this.savedQualifierBounds;
    if (savedBounds == null || savedQualifierBounds == null) {
      throw new BugInCF("restore() called before save()");
    }
    if (instantiation != null) {
      instantiation = null;
      lastInstantiationChange = instantiationChangeCounter.incrementAndGet();
    }
    bounds.clear();
    for (BoundKind kind : BoundKind.values()) {
      bounds.put(kind, new LinkedHashSet<>(getOfKind(savedBounds, kind)));
    }
    setInstantiationFromEqualBounds();
    qualifierBounds.clear();
    for (BoundKind kind : BoundKind.values()) {
      qualifierBounds.put(kind, new LinkedHashSet<>(getOfKind(savedQualifierBounds, kind)));
    }
    // The bounds that resulted from incorporating the replaced bounds have been discarded.
    for (Set<AbstractType> replaced : replacedBounds.values()) {
      replaced.clear();
    }
  }

  /**
   * Sets {@code instantiation} to {@code type}, unless it is already equal to {@code type},
   * including in the type arguments of their enclosing types.
   *
   * @param type the proper type to which this variable is instantiated; it must be a reference
   *     type, because an inference variable can only be instantiated to a reference type
   * @return true if {@code instantiation} changed
   */
  private boolean setInstantiation(ProperType type) {
    assert !type.getTypeKind().isPrimitive()
        : "instantiation of " + variable + " is the primitive type " + type;
    // ProperType#equals compares ignoreAnnotations, so an instantiation that ignores annotations is
    // replaced by an otherwise-equal one that does not.  ProperType#equals compares the type
    // arguments of enclosing types too, so a refreshed instantiation that differs only in them
    // replaces the current one.
    if (type.equals(instantiation)) {
      // Leave lastInstantiationChange unchanged; see its Javadoc.
      return false;
    }
    instantiation = type;
    lastInstantiationChange = instantiationChangeCounter.incrementAndGet();
    return true;
  }

  /**
   * Returns a stamp that records when the current instantiation of this variable last changed: when
   * it was set to a type that differs from the previous one, or cleared. Setting it to a type equal
   * to the current one does not change this stamp. A stamp is larger than the stamp of every
   * earlier change to the instantiation of any variable.
   *
   * @return a stamp that records when the current instantiation of this variable last changed, or 0
   *     if it has never changed
   */
  long getLastInstantiationChange() {
    return lastInstantiationChange;
  }

  /**
   * Makes {@code type} this variable's instantiation, unless the primary annotations of {@code
   * type} are ignored and those of {@link #instantiation} are not (see {@link
   * AbstractType#ignoreAnnotations}). Among bounds of the same kind, the later one is used.
   *
   * @param type a proper {@code EQUAL} bound of this variable
   */
  private void setInstantiationFromEqualBound(ProperType type) {
    if (instantiation == null || !type.ignoreAnnotations || instantiation.ignoreAnnotations) {
      setInstantiation(type);
    }
  }

  /**
   * Sets {@code instantiation} from the proper {@code EQUAL} bounds of this variable, if it has
   * any, choosing among them as {@link #setInstantiationFromEqualBound} does.
   */
  private void setInstantiationFromEqualBounds() {
    for (AbstractType t : getBoundsOfKind(BoundKind.EQUAL)) {
      if (t.isProper()) {
        setInstantiationFromEqualBound((ProperType) t);
      }
    }
  }

  /**
   * Returns true if this has a throws bound.
   *
   * @return true if this has a throws bound
   */
  public boolean hasThrowsBound() {
    return hasThrowsBound;
  }

  /**
   * Sets whether this has a throws bound.
   *
   * @param b true if this has a throws bound
   */
  public void setHasThrowsBound(boolean b) {
    hasThrowsBound = b;
  }

  /**
   * Adds {@code otherType} as a bound against this variable. A proper {@code EQUAL} bound is boxed
   * before it is added.
   *
   * <p>If {@code otherType} is a bound that applying instantiations has replaced (see {@link
   * #replacedBounds}), then this method does not add it. If it is a use of a variable, then this
   * method does give that variable the qualifier bounds that this variable's qualifier bounds
   * imply, because this variable might have gotten qualifier bounds since {@code otherType} was
   * replaced.
   *
   * @param parent the constraint whose reduction created this bound, or null if no constraint did
   * @param kind the kind of bound
   * @param otherType the bound type
   * @return true if a new bound was added
   */
  public boolean addBound(@Nullable Constraint parent, BoundKind kind, AbstractType otherType) {
    if (otherType.isUseOfVariable() && ((UseOfVariable) otherType).getVariable() == variable) {
      return false;
    }
    AbstractType boundType = otherType;
    if (kind == BoundKind.EQUAL && otherType.isProper()) {
      // An inference variable can only be instantiated to a reference type, so box the bound
      // before storing it.  Storing the boxed type keeps the bound consistent with the
      // instantiation, so that recomputing the instantiation from the bounds, as restore() does,
      // yields a reference type.
      boundType = ((ProperType) otherType).boxType();
    }
    if (getOfKind(replacedBounds, kind).contains(boundType)) {
      addQualifierBoundsToBoundVariable(kind, boundType);
      return false;
    }
    if (getBoundsOfKind(kind).add(boundType)) {
      if (kind == BoundKind.EQUAL && boundType.isProper()) {
        // Set the instantiation only from a bound that the set accepts.  The set rejects a bound
        // that equals a stored one (see ProperType#equals, which compares the type arguments
        // of enclosing types too).  Setting the instantiation from a rejected bound would make it
        // differ from what setInstantiationFromEqualBounds computes from the stored bounds, as
        // restore() does.
        setInstantiationFromEqualBound((ProperType) boundType);
      }
      addConstraintsFromComplementaryBounds(parent, kind, boundType);
      if (!boundType.ignoreAnnotations) {
        Set<AbstractQualifier> aQuals = boundType.getQualifiers();
        addConstraintsFromComplementaryQualifierBounds(kind, aQuals);
      }
      return true;
    }
    return false;
  }

  /**
   * Adds {@code qualifiers} as a qualifier bound against this variable.
   *
   * @param kind the kind of bound
   * @param qualifiers the qualifiers
   */
  public void addQualifierBound(BoundKind kind, Set<? extends AbstractQualifier> qualifiers) {
    addConstraintsFromComplementaryQualifierBounds(kind, qualifiers);
    addConstraintsFromComplementaryBounds(kind, qualifiers);
    getQualifierBoundsOfKind(kind).addAll(qualifiers);
  }

  /**
   * Adds constraints created via incorporation of the bound. See JLS 18.3.1.
   *
   * @param kind the kind of bound
   * @param qualifiers the qualifiers
   */
  public void addConstraintsFromComplementaryQualifierBounds(
      BoundKind kind, Set<? extends AbstractQualifier> qualifiers) {
    Set<AbstractQualifier> equalBounds = getQualifierBoundsOfKind(BoundKind.EQUAL);
    switch (kind) {
      case EQUAL -> {
        addQualifierConstraint(qualifiers, equalBounds, Kind.QUALIFIER_EQUALITY);
        addQualifierConstraint(
            getQualifierBoundsOfKind(BoundKind.LOWER), qualifiers, Kind.QUALIFIER_SUBTYPE);
        addQualifierConstraint(
            qualifiers, getQualifierBoundsOfKind(BoundKind.UPPER), Kind.QUALIFIER_SUBTYPE);
      }
      case LOWER -> {
        addQualifierConstraint(qualifiers, equalBounds, Kind.QUALIFIER_SUBTYPE);
        addQualifierConstraint(
            qualifiers, getQualifierBoundsOfKind(BoundKind.UPPER), Kind.QUALIFIER_SUBTYPE);
      }
      default -> { // UPPER
        addQualifierConstraint(equalBounds, qualifiers, Kind.QUALIFIER_SUBTYPE);
        addQualifierConstraint(
            getQualifierBoundsOfKind(BoundKind.LOWER), qualifiers, Kind.QUALIFIER_SUBTYPE);
      }
    }
  }

  /**
   * Adds a {@link QualifierTyping} constraint for a qualifier in {@code setT} and the qualifier in
   * {@code setS} in the same hierarchy.
   *
   * @param setT a set of abstract qualifiers on the left side of the constraint
   * @param setS a set of abstract qualifiers on the right side of the constraint
   * @param kind the kind of constraint
   */
  private void addQualifierConstraint(
      Set<? extends AbstractQualifier> setT, Set<? extends AbstractQualifier> setS, Kind kind) {
    QualifierTyping.addQualifierConstraints(constraints, setT, setS, kind);
  }

  /**
   * Adds constraints created via incorporation of the bound. See JLS 18.3.1.
   *
   * @param parent the constraint whose reduction created this bound, or null if no constraint did
   * @param kind the kind of bound
   * @param boundType the type of the bound
   */
  @SuppressWarnings("interning:not.interned") // Checking for exact object.
  public void addConstraintsFromComplementaryBounds(
      @Nullable Constraint parent, BoundKind kind, AbstractType boundType) {
    switch (kind) {
      case EQUAL -> {
        for (AbstractType t : getBoundsOfKind(BoundKind.EQUAL)) {
          if (boundType != t) {
            addComplementaryBoundConstraint(parent, boundType, t, Kind.TYPE_EQUALITY);
          }
        }
        for (AbstractType t : getBoundsOfKind(BoundKind.LOWER)) {
          if (boundType != t) {
            addComplementaryBoundConstraint(parent, t, boundType, Kind.SUBTYPE);
          }
        }
        for (AbstractType t : getBoundsOfKind(BoundKind.UPPER)) {
          if (boundType != t) {
            addComplementaryBoundConstraint(parent, boundType, t, Kind.SUBTYPE);
          }
        }
      }
      case LOWER -> {
        for (AbstractType t : getBoundsOfKind(BoundKind.EQUAL)) {
          if (boundType != t) {
            addComplementaryBoundConstraint(parent, boundType, t, Kind.SUBTYPE);
          }
        }
        for (AbstractType t : getBoundsOfKind(BoundKind.UPPER)) {
          if (boundType != t) {
            addComplementaryBoundConstraint(parent, boundType, t, Kind.SUBTYPE);
          }
        }
      }
      case UPPER -> {
        for (AbstractType t : getBoundsOfKind(BoundKind.EQUAL)) {
          if (boundType != t) {
            addComplementaryBoundConstraint(parent, t, boundType, Kind.SUBTYPE);
          }
        }
        for (AbstractType t : getBoundsOfKind(BoundKind.LOWER)) {
          if (boundType != t) {
            addComplementaryBoundConstraint(parent, t, boundType, Kind.SUBTYPE);
          }
        }
        // When a bound set contains a pair of bounds var <: S and var <: T, and there exists
        // a supertype of S of the form G<S1, ..., Sn> and
        // a supertype of T of the form G<T1,..., Tn> (for some generic class or interface, G),
        // then for all i (1 <= i <= n), if Si and Ti are types (not wildcards),
        // the constraint formula <Si = Ti> is implied.
        if (boundType.isInferenceType() || boundType.isProper()) {
          for (AbstractType t : getBoundsOfKind(BoundKind.UPPER)) {
            // `boundType` has already been added to the upper bounds.
            if (boundType != t && (t.isProper() || t.isInferenceType())) {
              constraints.addAll(getConstraintsFromParameterized(parent, boundType, t));
            }
          }
        }
      }
    }
    addQualifierBoundsToBoundVariable(kind, boundType);
  }

  /**
   * If {@code boundType} is a use of a variable, and its annotations are not ignored, then gives
   * that variable the qualifier bounds that this variable's qualifier bounds imply.
   *
   * @param kind the kind of bound
   * @param boundType the type of a bound on this variable
   */
  private void addQualifierBoundsToBoundVariable(BoundKind kind, AbstractType boundType) {
    if (boundType.isUseOfVariable() && !boundType.ignoreAnnotations) {
      // This variable's qualifier bounds imply qualifier bounds on `boundVar`.  Which ones is
      // determined by the direction of the bound relating the two variables.  This is the same
      // reasoning as in addConstraintsFromComplementaryBounds(BoundKind, Set), viewed from the
      // other variable.
      UseOfVariable boundVar = (UseOfVariable) boundType;
      switch (kind) {
        case EQUAL -> {
          // boundVar = this variable, so every qualifier bound holds of boundVar as well.
          boundVar.addQualifierBound(BoundKind.EQUAL, getQualifierBoundsOfKind(BoundKind.EQUAL));
          boundVar.addQualifierBound(BoundKind.LOWER, getQualifierBoundsOfKind(BoundKind.LOWER));
          boundVar.addQualifierBound(BoundKind.UPPER, getQualifierBoundsOfKind(BoundKind.UPPER));
        }
        case LOWER -> {
          // boundVar <: this variable, so from `this variable = q` and `this variable <: q` it
          // follows that boundVar <: q.  Nothing follows from `q <: this variable`.
          boundVar.addQualifierBound(BoundKind.UPPER, getQualifierBoundsOfKind(BoundKind.EQUAL));
          boundVar.addQualifierBound(BoundKind.UPPER, getQualifierBoundsOfKind(BoundKind.UPPER));
        }
        case UPPER -> {
          // this variable <: boundVar, so from `this variable = q` and `q <: this variable` it
          // follows that q <: boundVar.  Nothing follows from `this variable <: q`.
          boundVar.addQualifierBound(BoundKind.LOWER, getQualifierBoundsOfKind(BoundKind.EQUAL));
          boundVar.addQualifierBound(BoundKind.LOWER, getQualifierBoundsOfKind(BoundKind.LOWER));
        }
      }
    }
  }

  /**
   * Adds to {@link #constraints} a constraint that is implied by a complementary pair of bounds.
   *
   * @param parent the constraint whose reduction created the bound that implies the new constraint,
   *     or null if no constraint did
   * @param s left-hand side type of the new constraint
   * @param t right-hand side type of the new constraint
   * @param kind the kind of the new constraint
   */
  private void addComplementaryBoundConstraint(
      @Nullable Constraint parent, AbstractType s, AbstractType t, Kind kind) {
    constraints.add(new Typing(parent, "From complementary bound", s, t, kind, false));
  }

  /**
   * Adds constraints from complementary bounds.
   *
   * <p>The qualifier bounds are copied to each variable that a bound of this variable is a use of,
   * but only in the hierarchies in which that use has no primary annotation, because a primary
   * annotation determines the qualifier of the use in its hierarchy; see {@link
   * UseOfVariable#addQualifierBound}.
   *
   * @param kind kind of bound
   * @param s qualifiers
   */
  public void addConstraintsFromComplementaryBounds(
      BoundKind kind, Set<? extends AbstractQualifier> s) {
    // Copy bound to equal variables
    for (AbstractType t : getBoundsOfKind(BoundKind.EQUAL)) {
      copyQualifierBound(t, kind, s);
    }

    if (kind == BoundKind.EQUAL || kind == BoundKind.UPPER) {
      for (AbstractType t : getBoundsOfKind(BoundKind.LOWER)) {
        copyQualifierBound(t, BoundKind.UPPER, s);
      }
    }

    if (kind == BoundKind.EQUAL || kind == BoundKind.LOWER) {
      for (AbstractType t : getBoundsOfKind(BoundKind.UPPER)) {
        copyQualifierBound(t, BoundKind.LOWER, s);
      }
    }
  }

  /**
   * If {@code bound} is a use of a variable, adds to that variable's qualifier bounds of kind
   * {@code kind} the elements of {@code qualifiers} that are in hierarchies in which the use has no
   * primary annotation. A primary annotation determines the qualifier of the use in its own
   * hierarchy, so a qualifier in that hierarchy says nothing about the variable.
   *
   * @param bound a bound of this variable
   * @param kind the kind of qualifier bound to add to the variable that {@code bound} is a use of
   * @param qualifiers the qualifiers to add
   */
  private static void copyQualifierBound(
      AbstractType bound, BoundKind kind, Set<? extends AbstractQualifier> qualifiers) {
    if (bound.isUseOfVariable()) {
      UseOfVariable use = (UseOfVariable) bound;
      VariableBounds otherBounds = use.getVariable().getBounds();
      otherBounds.getQualifierBoundsOfKind(kind).addAll(use.inUnannotatedHierarchies(qualifiers));
    }
  }

  /**
   * Returns the constraints between the type arguments to {@code s} and {@code t}.
   *
   * <p>If there exists a supertype of S of the form {@code G<S1, ..., Sn>} and a supertype of T of
   * the form {@code G<T1,..., Tn>} (for some generic class or interface, G), then for all i ({@code
   * 1 <= i <= n}), if Si and Ti are types (not wildcards), the constraint formula {@code <Si = Ti>}
   * is implied.
   *
   * <p>If G is an inner class, then its enclosing types contribute type arguments as well, and the
   * same constraint formula is implied between each pair of them.
   *
   * <p>The implied constraints ignore the qualifiers of a type argument that is {@link
   * org.checkerframework.framework.qual.Covariant} or that is a self-reference to one of the
   * bounds; see {@link #isSelfReferentialTypeArgument}. Two bounds imply nothing about such a
   * qualifier.
   *
   * @param parent the constraint whose reduction created the bound that implies the returned
   *     constraints, or null if no constraint did
   * @param s a type argument
   * @param t a type argument
   * @return the constraints between the type arguments to {@code s} and {@code t}
   */
  private List<Constraint> getConstraintsFromParameterized(
      @Nullable Constraint parent, AbstractType s, AbstractType t) {
    ParameterizedSupers pair = context.inferenceTypeFactory.getParameterizedSupers(s, t);

    if (pair == null) {
      return new ArrayList<>();
    }

    List<Constraint> constraints = new ArrayList<>();
    // An inner class type's own type arguments are not all of the type arguments it contains; its
    // enclosing types contribute more, which getTypeArguments() omits.
    AbstractType sAsSuper = pair.aAsSuper();
    AbstractType tAsSuper = pair.bAsSuper();
    while (sAsSuper != null && tAsSuper != null) {
      addConstraintsFromTypeArguments(parent, s, sAsSuper, t, tAsSuper, constraints);
      sAsSuper = sAsSuper.getEnclosingType();
      tAsSuper = tAsSuper.getEnclosingType();
    }
    return constraints;
  }

  /**
   * Returns true if this variable can have both {@code s} and {@code t} as upper bounds: the
   * constraints that incorporating the two bounds implies (see {@link
   * #getConstraintsFromParameterized}) all reduce to true. For example, {@code List<@Nullable
   * String>} and {@code List<@NonNull String>} are not compatible, but {@code @Nullable
   * List<String>} and {@code @NonNull List<String>} are. This method does not change any bounds.
   *
   * @param s a proper type that is not a wildcard
   * @param t a proper type that is not a wildcard
   * @return true if {@code s} and {@code t} are compatible as upper bounds of this variable
   */
  boolean areCompatibleUpperBounds(ProperType s, ProperType t) {
    // Because `s` and `t` are proper types, each constraint is an equality of two proper types that
    // are not wildcards, so a single reduction step determines whether it holds.
    for (Constraint constraint : getConstraintsFromParameterized(null, s, t)) {
      if (constraint.reduce(context) != ConstraintSet.TRUE) {
        return false;
      }
    }
    return true;
  }

  /**
   * Adds to {@code constraints} the constraints between the type arguments of {@code sAsSuper} and
   * those of {@code tAsSuper}, which are parameterizations of the same generic class: either a
   * supertype of both {@code s} and {@code t}, or an enclosing type of that supertype.
   *
   * @param parent the constraint whose reduction created the bound that implies the new
   *     constraints, or null if no constraint did
   * @param s a bound of this variable
   * @param sAsSuper a parameterized supertype of {@code s}, or an enclosing type of one
   * @param t a bound of this variable
   * @param tAsSuper the parameterization of the same class for {@code t} that {@code sAsSuper} is
   *     for {@code s}
   * @param constraints the list to which to add the implied constraints
   */
  private void addConstraintsFromTypeArguments(
      @Nullable Constraint parent,
      AbstractType s,
      AbstractType sAsSuper,
      AbstractType t,
      AbstractType tAsSuper,
      List<Constraint> constraints) {
    String description = "Constraint from parameterized bound";

    List<AbstractType> sAsSuperTypeArguments = sAsSuper.getTypeArguments();
    assert sAsSuperTypeArguments != null
        : "@AssumeAssertion(nullness): sAsSuper is a declared type";
    List<AbstractType> tAsSuperTypeArguments = tAsSuper.getTypeArguments();
    assert tAsSuperTypeArguments != null
        : "@AssumeAssertion(nullness): tAsSuper is a declared type";
    if (sAsSuperTypeArguments.size() != tAsSuperTypeArguments.size()) {
      if (sAsSuper.isRaw() || tAsSuper.isRaw()) {
        // A raw type has no type arguments, so the two types imply nothing about one another's.
        return;
      }
      throw new BugInCF(
          "Parameterized supertypes %s and %s have different numbers of type arguments.",
          sAsSuper, tAsSuper);
    }

    // At a covariant type argument of G, a type whose supertype is one of these
    // parameterizations can still be a subtype of the other, so the qualifiers need not match.
    // The cast is safe because getTypeArguments() above returned non-null.
    List<Integer> covariantArgIndexes =
        context
            .typeFactory
            .getTypeHierarchy()
            .getCovariantArgIndexes((AnnotatedDeclaredType) sAsSuper.getAnnotatedType());

    for (int i = 0; i < sAsSuperTypeArguments.size(); i++) {
      AbstractType si = sAsSuperTypeArguments.get(i);
      AbstractType ti = tAsSuperTypeArguments.get(i);
      if (si.getTypeKind() != TypeKind.WILDCARD && ti.getTypeKind() != TypeKind.WILDCARD) {
        // If the type argument is covariant, then si and ti are merely supertypes of the
        // corresponding type argument of this variable; that relates each of their qualifiers to
        // that type argument's qualifier, but not to one another.  If the type argument is a
        // self-reference to the bound with the bound's own qualifier, then that qualifier came
        // from the bound rather than from a programmer.  In either case, the two bounds imply
        // nothing about the two qualifiers.
        boolean qualifiersMustMatch =
            !covariantArgIndexes.contains(i)
                && !isSelfReferentialTypeArgument(sAsSuper, s, si)
                && !isSelfReferentialTypeArgument(tAsSuper, t, ti);
        // JLS 18.3.1 implies si = ti.  javac deviates: it adds no bound to a capture variable for
        // a wildcard (Type.UndetVar#addBound), so the equality matters only when the other side is
        // an ordinary inference variable.  Follow javac; otherwise, the capture α of
        // `? extends Integer` for `V extends Comparable<V>` gets α = Integer from its upper bounds
        // Integer and Comparable<α>, contradicting javac and crashing.  See Issue8323.java.
        if (!hasCapturedWildcardButNoOrdinaryVariable(si, ti)) {
          constraints.add(
              new Typing(parent, description, si, ti, Kind.TYPE_EQUALITY, qualifiersMustMatch));
        } else if (qualifiersMustMatch && !si.ignoreAnnotations && !ti.ignoreAnnotations) {
          // javac has no qualifiers, so its rule says nothing about them; keep their equality.  A
          // use of a variable without a primary annotation has no qualifiers, so its variable
          // gets the other side's qualifiers as a bound instead.
          Set<? extends AbstractQualifier> siQualifiers =
              AbstractQualifier.removeUnsolvedPolymorphic(si.getQualifiers());
          Set<? extends AbstractQualifier> tiQualifiers =
              AbstractQualifier.removeUnsolvedPolymorphic(ti.getQualifiers());
          if (si.isUseOfVariable()) {
            ((UseOfVariable) si).addQualifierBound(BoundKind.EQUAL, tiQualifiers);
          }
          if (ti.isUseOfVariable()) {
            ((UseOfVariable) ti).addQualifierBound(BoundKind.EQUAL, siQualifiers);
          }
          ConstraintSet qualifierConstraints = new ConstraintSet();
          QualifierTyping.addQualifierConstraints(
              qualifierConstraints, siQualifiers, tiQualifiers, Kind.QUALIFIER_EQUALITY);
          while (!qualifierConstraints.isEmpty()) {
            constraints.add(qualifierConstraints.pop());
          }
        }
      }
    }
  }

  /**
   * Returns true if one of {@code a} and {@code b} is a use of a capture variable for a wildcard
   * and the other is not a use of an ordinary inference variable.
   *
   * @param a a type
   * @param b another type
   * @return true if one of {@code a} and {@code b} is a use of a capture variable for a wildcard
   *     and the other is not a use of an ordinary inference variable
   */
  private static boolean hasCapturedWildcardButNoOrdinaryVariable(AbstractType a, AbstractType b) {
    return (isUseOfCapturedWildcard(a) && !isUseOfOrdinaryVariable(b))
        || (isUseOfCapturedWildcard(b) && !isUseOfOrdinaryVariable(a));
  }

  /**
   * Returns true if {@code type} is a use of a capture variable for a wildcard.
   *
   * @param type a type
   * @return true if {@code type} is a use of a capture variable for a wildcard
   */
  private static boolean isUseOfCapturedWildcard(AbstractType type) {
    return type.isUseOfVariable() && ((UseOfVariable) type).getVariable().isCapturedWildcard();
  }

  /**
   * Returns true if {@code type} is a use of an inference variable that is not a capture variable
   * for a wildcard.
   *
   * @param type a type
   * @return true if {@code type} is a use of an inference variable that is not a capture variable
   *     for a wildcard
   */
  private static boolean isUseOfOrdinaryVariable(AbstractType type) {
    return type.isUseOfVariable() && !((UseOfVariable) type).getVariable().isCapturedWildcard();
  }

  /**
   * Returns true if {@code typeArgument} is a self-reference to {@code type} that has the same
   * qualifier as {@code type}. Only two kinds of {@code type} have such a type argument.
   *
   * <ul>
   *   <li>A use of an F-bounded type variable, such as {@code S} declared as {@code S extends
   *       Store<S>}: the upper bound of the use {@code @Nullable S} is {@code @Nullable
   *       Store<@Nullable S>}, whose type argument has the qualifier that was written on the use.
   *   <li>An enum class {@code E}: its supertype is {@code Enum<E>}, which in turn implements
   *       {@code Comparable<E>}, and {@code SupertypeFinder.createEnumSuperType} copies the
   *       qualifier of {@code E} onto the type argument of each.
   * </ul>
   *
   * @param typeAsSuper a parameterized supertype of {@code type}
   * @param type a type
   * @param typeArgument a type argument of {@code typeAsSuper}
   * @return true if {@code typeArgument} is a self-reference to {@code type} with the same
   *     qualifier as {@code type}
   */
  private boolean isSelfReferentialTypeArgument(
      AbstractType typeAsSuper, AbstractType type, AbstractType typeArgument) {
    if (!context.typeFactory.types.isSameType(typeArgument.getJavaType(), type.getJavaType())) {
      return false;
    }
    // A qualifier that differs from the one on `type` was written by a programmer at an invariant
    // position, as in `enum E implements Box<@Untainted E>`.
    if (!typeArgument.getQualifiers().equals(type.getQualifiers())) {
      return false;
    }
    if (type.getTypeKind() == TypeKind.TYPEVAR) {
      return true;
    }
    TypeElement element = TypesUtils.getTypeElement(type.getJavaType());
    if (element == null || element.getKind() != ElementKind.ENUM) {
      return false;
    }
    // Only `Enum<E>` and the `Comparable<E>` that it implements get their qualifier from `E`.  An
    // interface that the enum declaration itself parameterizes by the enum, as in `enum E
    // implements Box<E>`, has a written qualifier at an invariant position.
    return TypesUtils.isDeclaredOfName(typeAsSuper.getJavaType(), ENUM_SELF_PARAMETERIZED);
  }

  /**
   * Returns true if this variable only has bounds against proper types.
   *
   * @return true if this variable only has bounds against proper types
   */
  public boolean onlyProperBounds() {
    for (BoundKind k : BoundKind.values()) {
      for (AbstractType bound : getBoundsOfKind(k)) {
        if (!bound.isProper()) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * Returns all lower bounds that are proper types.
   *
   * @return all lower bounds that are proper types
   */
  public Set<ProperType> findProperLowerBounds() {
    LinkedHashSet<ProperType> set = new LinkedHashSet<>();
    for (AbstractType bound : getBoundsOfKind(BoundKind.LOWER)) {
      if (bound.isProper()) {
        set.add((ProperType) bound);
      }
    }
    return set;
  }

  /**
   * Returns all lower bounds that are proper types, and all proper {@code EQUAL} bounds whose
   * primary annotations are ignored (see {@link AbstractType#ignoreAnnotations}). Such an {@code
   * EQUAL} bound is a lower bound too: the bound {@code this = X} implies {@code X <: this}, and
   * because the primary annotations of {@code X} are ignored, {@code X} constrains the annotations
   * of this variable no more than a lower bound does.
   *
   * @return all proper lower bounds and all proper {@code EQUAL} bounds whose primary annotations
   *     are ignored
   */
  public Set<ProperType> findProperLowerAndIgnoringEqualBounds() {
    Set<ProperType> set = findProperLowerBounds();
    for (AbstractType bound : getBoundsOfKind(BoundKind.EQUAL)) {
      if (bound.isProper() && bound.ignoreAnnotations) {
        set.add((ProperType) bound);
      }
    }
    return set;
  }

  /**
   * Returns all upper bounds that are proper types.
   *
   * @return all upper bounds that are proper types
   */
  public Set<ProperType> findProperUpperBounds() {
    LinkedHashSet<ProperType> set = new LinkedHashSet<>();
    for (AbstractType bound : getBoundsOfKind(BoundKind.UPPER)) {
      if (bound.isProper()) {
        set.add((ProperType) bound);
      }
    }
    return set;
  }

  /**
   * Returns all upper bounds, including those that are uses of inference variables. JLS 18.4
   * requires the greatest lower bound of all the upper bounds, not just the proper ones.
   *
   * @return all upper bounds
   */
  public Set<AbstractType> upperBounds() {
    return new LinkedHashSet<>(getBoundsOfKind(BoundKind.UPPER));
  }

  /**
   * Applies instantiations to all bounds and constraints of this variable.
   *
   * @return true if any of the bounds changed
   */
  @SuppressWarnings("interning:not.interned") // Checking for exact object.
  public boolean applyInstantiationsToBounds() {
    boolean changed = false;
    // The instantiation is set from one of this variable's proper EQUAL bounds, so applying
    // instantiations to the bounds below may replace it.  This is the result of applying
    // instantiations to that bound, or null if the bound is unchanged.
    AbstractType refreshedInstantiation = null;
    for (Map.Entry<BoundKind, Set<AbstractType>> entry : bounds.entrySet()) {
      Set<AbstractType> boundList = entry.getValue();
      if (boundList.isEmpty()) {
        // Most variables have no bound of most kinds, and iterating a LinkedHashSet allocates.
        continue;
      }
      // Collect the new bounds in a list rather than a set: an ArrayList does not hash its
      // elements, and hashing an AbstractType is expensive.  Most calls to this method replace
      // no bound at all, and then the addAll() below -- the only place that hashes every bound
      // -- is skipped.
      List<AbstractType> newBounds = new ArrayList<>(boundList.size());
      boolean boundListChanged = false;
      for (AbstractType bound : boundList) {
        AbstractType newBound = bound.applyInstantiations();
        if (newBound != bound) {
          if (bound == instantiation) {
            refreshedInstantiation = newBound;
          }
          boundListChanged = true;
          if (!bound.isProper()) {
            getOfKind(replacedBounds, entry.getKey()).add(bound);
          }
          if (!boundList.contains(newBound)) {
            changed = true;
          }
        }
        newBounds.add(newBound);
      }
      if (boundListChanged) {
        // `boundList` is a LinkedHashSet, so re-adding the bounds in order discards duplicates
        // and keeps each remaining bound at the position of its first occurrence.
        boundList.clear();
        boundList.addAll(newBounds);
      }
    }
    constraints.applyInstantiations();

    // If this variable's instantiation was made by applying another variable's instantiation that
    // ignores annotations, then apply instantiations again, in case that other instantiation has
    // changed; see ProperType#applyInstantiations.
    if (instantiation != null) {
      AbstractType refreshed =
          refreshedInstantiation != null
              ? refreshedInstantiation
              : instantiation.applyInstantiations();
      // Report progress only if the stored instantiation changes; otherwise, a refresh that yields
      // a new but equal instantiation would report progress on every round of incorporation.
      if (refreshed != instantiation && setInstantiation((ProperType) refreshed)) {
        changed = true;
      }
    }

    // A bound that has just become proper can replace an instantiation that ignores annotations.
    if (changed && (instantiation == null || instantiation.ignoreAnnotations)) {
      setInstantiationFromEqualBounds();
    }
    return changed;
  }

  /**
   * Returns all variables contained in a bound against this variable.
   *
   * @return all variables contained in a bound against this variable
   */
  public Collection<? extends Variable> getVariablesContainedInBounds() {
    List<Variable> contained = new ArrayList<>();
    for (Set<AbstractType> boundList : bounds.values()) {
      for (AbstractType bound : boundList) {
        contained.addAll(bound.getInferenceVariables());
      }
    }
    return contained;
  }

  /**
   * Returns the instantiation of this variable, or null if this variable has no instantiation.
   *
   * @return the instantiation of this variable, or null
   */
  public @Nullable ProperType getInstantiation() {
    return instantiation;
  }

  /**
   * Returns true if this has an instantiation.
   *
   * @return true if this has an instantiation
   */
  public boolean hasInstantiation() {
    return instantiation != null;
  }

  /**
   * Returns true if any bound is a primitive wrapper type.
   *
   * @return true if any bound is a primitive wrapper type
   */
  public boolean hasPrimitiveWrapperBound() {
    for (Set<AbstractType> boundList : bounds.values()) {
      for (AbstractType bound : boundList) {
        if (bound.isProper() && TypesUtils.isBoxedPrimitive(bound.getJavaType())) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns true if any lower or equal bound is a parameterized type with at least one wildcard as
   * a type argument.
   *
   * @return true if any lower or equal bound is a parameterized type with at least one wildcard for
   *     a type argument
   */
  public boolean hasWildcardParameterizedLowerOrEqualBound() {
    for (AbstractType type : getBoundsOfKind(BoundKind.EQUAL)) {
      if (!type.isUseOfVariable() && type.isWildcardParameterizedType()) {
        return true;
      }
    }
    for (AbstractType type : getBoundsOfKind(BoundKind.LOWER)) {
      if (!type.isUseOfVariable() && type.isWildcardParameterizedType()) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if this bound set contains two bounds of the forms {@code S1 <: var} and {@code S2
   * <: var}, where S1 and S2 have supertypes that are two different parameterizations of the same
   * generic class or interface.
   *
   * @return true if this bound set contains two bounds of the forms {@code S1 <: var} and {@code S2
   *     <: var}, where S1 and S2 have supertypes that are two different parameterizations of the
   *     same generic class or interface
   */
  public boolean hasLowerBoundDifferentParam() {
    List<AbstractType> parameteredTypes = new ArrayList<>();
    for (AbstractType type : getBoundsOfKind(BoundKind.LOWER)) {
      if (type.isProper() && type.isParameterizedType()) {
        parameteredTypes.add(type);
      }
    }
    for (int i = 0; i < parameteredTypes.size(); i++) {
      AbstractType s1 = parameteredTypes.get(i);
      for (int j = i + 1; j < parameteredTypes.size(); j++) {
        AbstractType s2 = parameteredTypes.get(j);
        ParameterizedSupers supers = context.inferenceTypeFactory.getParameterizedSupers(s1, s2);
        if (supers == null) {
          continue;
        }
        if (!annotatedTypeArguments(supers.aAsSuper())
            .equals(annotatedTypeArguments(supers.bAsSuper()))) {
          return true;
        }
      }
    }

    return false;
  }

  /**
   * Returns the annotated types of the type arguments of {@code type}.
   *
   * <p>This is a helper method for {@link #hasLowerBoundDifferentParam}. It compares the annotated
   * types rather than the {@link AbstractType}s because {@link AbstractType#equals} also compares
   * {@code ignoreAnnotations}, which is a property of a bound rather than of a parameterization:
   * two bounds that differ only in whether their annotations are ignored are the same
   * parameterization.
   *
   * @param type a declared type
   * @return the annotated types of the type arguments of {@code type}
   */
  private static List<AnnotatedTypeMirror> annotatedTypeArguments(AbstractType type) {
    List<AbstractType> typeArgs = type.getTypeArguments();
    assert typeArgs != null : "@AssumeAssertion(nullness): the caller passes a declared type";
    return CollectionsP.mapList(AbstractType::getAnnotatedType, typeArgs);
  }

  /**
   * Returns true if there exists an equal or lower bound against a type, S, such that S is not a
   * subtype of {@code G<...>}, but S is a subtype of the raw type {@code |G<...>|}, where {@code G}
   * is a generic class or interface for which the parameter of this method, {@code t}, is a
   * parameterization.
   *
   * @param t a parameterization of a generic class or interface, {@code G}
   * @return true if there exists an equal or lower bound against a type, S, such that S is not a
   *     subtype of {@code G<...>}, but S is a subtype of the raw type {@code |G<...>|}, where
   *     {@code G} is a generic class or interface for which the parameter of this method, {@code
   *     t}, is a parameterization
   */
  public boolean hasRawTypeLowerOrEqualBound(AbstractType t) {
    for (AbstractType type : getBoundsOfKind(BoundKind.LOWER)) {
      if (type.isUseOfVariable()) {
        continue;
      }
      AbstractType superTypeOfS = type.asSuper(t.getJavaType());
      if (superTypeOfS != null && superTypeOfS.isRaw()) {
        return true;
      }
    }

    for (AbstractType type : getBoundsOfKind(BoundKind.EQUAL)) {
      if (type.isUseOfVariable()) {
        continue;
      }
      AbstractType superTypeOfS = type.asSuper(t.getJavaType());
      if (superTypeOfS != null && superTypeOfS.isRaw()) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the constraints generated when incorporating a capture bound, or null if the
   * incorporation implies the bound false. See JLS 18.3.2.
   *
   * @param Ai the captured type argument
   * @param Bi the bound of the type variable
   * @return constraints generated when incorporating a capture bound, or null if the bound false is
   *     implied
   */
  public @Nullable ConstraintSet getWildcardConstraints(AbstractType Ai, AbstractType Bi) {
    ConstraintSet constraintSet = new ConstraintSet();
    String source = "Constraint from wildcard bound";

    // Only concerned with bounds against proper types or inference types.
    List<AbstractType> upperBoundsNonVar = new ArrayList<>();
    for (AbstractType bound : getBoundsOfKind(VariableBounds.BoundKind.UPPER)) {
      if (bound.isProper() || bound.isInferenceType()) {
        upperBoundsNonVar.add(bound);
      }
    }
    List<AbstractType> lowerBoundsNonVar = new ArrayList<>();
    for (AbstractType bound : getBoundsOfKind(VariableBounds.BoundKind.LOWER)) {
      if (bound.isProper() || bound.isInferenceType()) {
        lowerBoundsNonVar.add(bound);
      }
    }

    for (AbstractType bound : getBoundsOfKind(VariableBounds.BoundKind.EQUAL)) {
      if (bound.isProper() || bound.isInferenceType()) {
        if (TypesUtils.isCapturedOrSyntheticTypeVariable(bound.getJavaType())) {
          // Unlike javac, the Checker Framework may infer an expression a second time, against a
          // target type that a previous inference produced; in that case, ignore this bound
          // (adding no constraints for it) so that this inference reuses the exact value that the
          // previous inference computed.  That value is a captured type variable, or, if the
          // capture variable's bound contains itself, a fresh type variable that javac creates in
          // Infer#instantiateAsUninferredVars.
          continue;
        }
        // var = R implies the bound false
        return null;
      }
    }

    if (Ai.isUnboundWildcard()) {
      // R <: var implies the bound false
      if (!lowerBoundsNonVar.isEmpty()) {
        return null;
      }
      // var <: R implies the constraint formula <Bi theta <: R>
      for (AbstractType r : upperBoundsNonVar) {
        constraintSet.add(new Typing(source, Bi, r, TypeConstraint.Kind.SUBTYPE));
      }
    } else if (Ai.isUpperBoundedWildcard()) {
      // R <: var implies the bound false
      if (!lowerBoundsNonVar.isEmpty()) {
        return null;
      }
      AbstractType T = Ai.getWildcardUpperBound();
      if (Bi.isObject()) {
        // If Bi is Object, then var <: R implies the constraint formula <T <: R>
        for (AbstractType r : upperBoundsNonVar) {
          constraintSet.add(new Typing(source, T, r, TypeConstraint.Kind.SUBTYPE));
        }
      } else if (T.isObject()) {
        // If T is Object, then var <: R implies the constraint formula <Bi theta <: R>
        for (AbstractType r : upperBoundsNonVar) {
          constraintSet.add(new Typing(source, Bi, r, TypeConstraint.Kind.SUBTYPE));
        }
      }
      // else no constraint
    } else {
      // Super bounded wildcard
      // var <: R implies the constraint formula <Bi theta <: R>
      for (AbstractType r : upperBoundsNonVar) {
        constraintSet.add(new Typing(source, Bi, r, TypeConstraint.Kind.SUBTYPE));
      }

      // R <: var implies the constraint formula <R <: T>
      AbstractType T = Ai.getWildcardLowerBound();
      for (AbstractType r : lowerBoundsNonVar) {
        constraintSet.add(new Typing(source, r, T, TypeConstraint.Kind.SUBTYPE));
      }
    }
    return constraintSet;
  }
}
