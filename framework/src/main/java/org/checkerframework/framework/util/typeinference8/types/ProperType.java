package org.checkerframework.framework.util.typeinference8.types;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.VariableTree;
import com.sun.tools.javac.code.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedPrimitiveType;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.util.typeinference8.constraint.ConstraintSet;
import org.checkerframework.framework.util.typeinference8.constraint.ReductionResult;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext.ReplacedTypes;
import org.checkerframework.javacutil.AnnotationMirrorMap;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.TypesUtils;

/** A type that does not contain any inference variables. */
public class ProperType extends AbstractType {

  /**
   * The annotated type. Its underlying type is the Java type of this proper type; that is, {@link
   * #getJavaType()} returns {@code type.getUnderlyingType()}.
   */
  private final AnnotatedTypeMirror type;

  /**
   * Maps each polymorphic qualifier (in the type of the method or constructor being invoked) to the
   * qualifier variable that stands for it at this invocation. {@link #getQualifiers} replaces each
   * polymorphic qualifier that is a key by its variable.
   */
  private final AnnotationMirrorMap<QualifierVar> qualifierVars;

  /**
   * The type that this type was made from by applying instantiations, if at least one of those
   * instantiations ignores annotations (see {@link AbstractType#ignoreAnnotations}); otherwise,
   * null.
   *
   * <p>The origin records which positions of {@link #type} are ignored (see {@link
   * IgnoredAnnotations}): it has a use of a variable at each one. {@link #type} does not record
   * them.
   *
   * <p>Having an origin is independent of {@link AbstractType#ignoreAnnotations}, which concerns
   * only primary annotations. For example, suppose that the instantiation of {@code T} is
   * {@code @NonNull U} and ignores annotations. That instantiation has no origin, because it was
   * not made by applying instantiations. Applying it to {@code List<T>} gives {@code List<@NonNull
   * U>}, whose origin is {@code List<T>} but whose primary annotations are not ignored.
   */
  private final @Nullable InferenceType origin;

  /**
   * The inference variables that {@link #origin} contains (see {@link
   * InferenceType#getInferenceVariables}), or the empty list if {@link #origin} is null. It is
   * cached because {@link #applyInstantiations}, which is called on every round of incorporation,
   * needs it, and computing it traverses {@link #origin}. It is never mutated, so types with the
   * same origin share it.
   */
  private final Collection<Variable> originVariables;

  /**
   * If {@link #origin} is non-null, the value of {@link #instantiationVersion} for {@link
   * #originVariables} when this type was last found to be up to date; otherwise, 0. This type is up
   * to date if {@link #type} is what applying the current instantiations to {@link #origin} gives,
   * apart from primary annotations.
   *
   * <p>If the current version differs from this field, then the instantiation of some variable in
   * {@link #originVariables} has changed since this type was found to be up to date, so {@link
   * #type} may hold an instantiation that is no longer current. {@link #applyInstantiations} then
   * applies the current instantiations to {@link #origin} again.
   *
   * <p>It is {@link #NOT_UP_TO_DATE} if this type was made from a stale instantiation; see {@link
   * #refresh}.
   */
  private long upToDateVersion;

  /**
   * A value of {@link #upToDateVersion} that no value of {@link #instantiationVersion} equals, for
   * a type that is not known to be up to date for any version.
   */
  private static final long NOT_UP_TO_DATE = -1;

  /**
   * The state of the calls of {@link #refresh} in progress on one thread. It is per thread so that
   * compilations that run concurrently in one class loader do not share it.
   */
  private static final class RefreshState {
    /**
     * The types whose {@link ProperType#applyInstantiations} returned the type itself, without
     * bringing it up to date, because it was already bringing that type up to date, during the
     * calls of {@link ProperType#refresh} in progress. Each call of {@link ProperType#refresh}
     * examines the elements added during it. Cleared when no call of {@link ProperType#refresh} is
     * in progress.
     */
    final List<ProperType> staleReentrantReads = new ArrayList<>();

    /** The number of calls of {@link ProperType#refresh} in progress. */
    int refreshDepth = 0;

    /** Creates a new RefreshState. */
    RefreshState() {}
  }

  /** The state of the calls of {@link #refresh} in progress on the current thread. */
  @SuppressWarnings("nullness:type.argument") // The initial value is non-null and never changes.
  private static final ThreadLocal<RefreshState> refreshState =
      ThreadLocal.withInitial(RefreshState::new);

  /**
   * A <em>part</em> of a type is a type nested in it one level down: for example, {@code B<C>} is a
   * part of {@code A<B<C>>}, but {@code C} is not. This enum names the kinds of part that {@link
   * #partFromOrigin} or {@link #listPartFromOrigin} computes, such as the type arguments or the
   * enclosing type. Each part is cached in {@link PartCache#parts} or {@link PartCache#listParts},
   * depending on whether it is a single type or a list of types.
   */
  private enum PartKind {
    /** {@link ProperType#getTypeArguments}; cached in {@link PartCache#listParts}. */
    TYPE_ARGUMENTS,
    /** {@link ProperType#getEnclosingType}; cached in {@link PartCache#parts}. */
    ENCLOSING_TYPE,
    /** {@link ProperType#getComponentType}; cached in {@link PartCache#parts}. */
    COMPONENT_TYPE,
    /** {@link ProperType#getFunctionTypeParameterTypes}; cached in {@link PartCache#listParts}. */
    FUNCTION_TYPE_PARAMETER_TYPES,
    /** {@link ProperType#getFunctionTypeReturnType}; cached in {@link PartCache#parts}. */
    FUNCTION_TYPE_RETURN_TYPE,
    /** {@link ProperType#getWildcardLowerBound}; cached in {@link PartCache#parts}. */
    WILDCARD_LOWER_BOUND,
    /** {@link ProperType#getWildcardUpperBound}; cached in {@link PartCache#parts}. */
    WILDCARD_UPPER_BOUND,
    /** {@link ProperType#getIntersectionBounds}; cached in {@link PartCache#listParts}. */
    INTERSECTION_BOUNDS
  }

  /**
   * The parts of a proper type that were computed from its {@link ProperType#origin} when the
   * instantiations of the variables in its {@link ProperType#originVariables} were those at {@code
   * version}. The three maps are conceptually a single cache of the types computed from the origin;
   * they are separate only so that each map has precise key and value types.
   *
   * @param version the value of {@link ProperType#instantiationVersion} for {@link
   *     ProperType#originVariables} when the contents of the maps were computed
   * @param parts a map from a {@link PartKind} to the part of the type of that kind, for kinds
   *     whose part is a single type; see {@link ProperType#partFromOrigin}
   * @param listParts a map from a {@link PartKind} to the part of the type of that kind, for kinds
   *     whose part is a list of types; see {@link ProperType#listPartFromOrigin}
   * @param asSuper a map from a supertype to the type viewed as that supertype; see {@link
   *     ProperType#asSuper}
   */
  private record PartCache(
      long version,
      Map<PartKind, AbstractType> parts,
      Map<PartKind, List<AbstractType>> listParts,
      Map<TypeMirror, AbstractType> asSuper) {

    /**
     * Creates an empty cache.
     *
     * @param version the value of {@link ProperType#instantiationVersion} for {@link
     *     ProperType#originVariables} when the contents of the maps are computed
     */
    PartCache(long version) {
      this(version, new HashMap<>(), new HashMap<>(), new HashMap<>());
    }
  }

  /**
   * The parts of this type computed from {@link #origin}, or null if none have been computed. Only
   * a type with an origin caches its parts, because computing a part from the origin applies
   * instantiations. Access it through {@link #partCache()}, which replaces it when it is stale.
   */
  private @Nullable PartCache partCache = null;

  /**
   * True while {@link #applyInstantiations} is bringing this type up to date. A call of {@link
   * #applyInstantiations} on this type during that time returns this type, so that a type whose
   * origin depends on its own instantiation does not recurse forever.
   */
  private boolean refreshing = false;

  /**
   * Creates a proper type.
   *
   * @param type the annotated type
   * @param context the context
   */
  public ProperType(AnnotatedTypeMirror type, Java8InferenceContext context) {
    this(type, AnnotationMirrorMap.emptyMap(), context, false);
  }

  /**
   * Creates a proper type.
   *
   * @param type the annotated type
   * @param context the context
   * @param ignoreAnnotations true if the annotations on this type should be ignored
   */
  public ProperType(
      AnnotatedTypeMirror type, Java8InferenceContext context, boolean ignoreAnnotations) {
    this(type, AnnotationMirrorMap.emptyMap(), context, ignoreAnnotations);
  }

  /**
   * Creates a proper type.
   *
   * @param type the annotated type
   * @param qualifierVars a map from each polymorphic qualifier (in the type of the method or
   *     constructor being invoked) to the qualifier variable that stands for it at this invocation;
   *     see {@link #qualifierVars}
   * @param context the context
   * @param ignoreAnnotations true if the annotations on this type should be ignored
   */
  public ProperType(
      AnnotatedTypeMirror type,
      AnnotationMirrorMap<QualifierVar> qualifierVars,
      Java8InferenceContext context,
      boolean ignoreAnnotations) {
    this(type, qualifierVars, context, ignoreAnnotations, null);
  }

  /**
   * Creates a proper type.
   *
   * @param type the annotated type
   * @param qualifierVars a map from each polymorphic qualifier (in the type of the method or
   *     constructor being invoked) to the qualifier variable that stands for it at this invocation;
   *     see {@link #qualifierVars}
   * @param context the context
   * @param ignoreAnnotations true if the annotations on this type should be ignored
   * @param origin the type that {@code type} was made from by applying instantiations, at least one
   *     of which ignores annotations, or null; see {@link #origin}
   */
  ProperType(
      AnnotatedTypeMirror type,
      AnnotationMirrorMap<QualifierVar> qualifierVars,
      Java8InferenceContext context,
      boolean ignoreAnnotations,
      @Nullable InferenceType origin) {
    this(
        type,
        qualifierVars,
        context,
        ignoreAnnotations,
        origin,
        origin == null ? Collections.emptyList() : origin.getInferenceVariables());
  }

  /**
   * Creates a proper type.
   *
   * @param type the annotated type
   * @param qualifierVars a map from each polymorphic qualifier (in the type of the method or
   *     constructor being invoked) to the qualifier variable that stands for it at this invocation;
   *     see {@link #qualifierVars}
   * @param context the context
   * @param ignoreAnnotations true if the annotations on this type should be ignored
   * @param origin the type that {@code type} was made from by applying instantiations, at least one
   *     of which ignores annotations, or null; see {@link #origin}
   * @param originVariables the inference variables that {@code origin} contains, or the empty list
   *     if {@code origin} is null; see {@link #originVariables}
   */
  private ProperType(
      AnnotatedTypeMirror type,
      AnnotationMirrorMap<QualifierVar> qualifierVars,
      Java8InferenceContext context,
      boolean ignoreAnnotations,
      @Nullable InferenceType origin,
      Collection<Variable> originVariables) {
    super(context, ignoreAnnotations);
    this.type = type;
    this.qualifierVars = qualifierVars;
    this.origin = origin;
    this.originVariables = originVariables;
    this.upToDateVersion = instantiationVersion(originVariables);
    verifyType(this.type);
  }

  /**
   * Creates a proper type from the type of the expression.
   *
   * @param tree an expression tree
   * @param context the context
   */
  public ProperType(ExpressionTree tree, Java8InferenceContext context) {
    super(context, false);
    this.type = context.typeFactory.getAnnotatedType(tree);
    this.qualifierVars = AnnotationMirrorMap.emptyMap();
    this.origin = null;
    this.originVariables = Collections.emptyList();
    this.upToDateVersion = 0;
    verifyType(this.type);
  }

  /**
   * Creates a proper type from the type of the variable.
   *
   * @param varTree a variable tree
   * @param context the context
   */
  public ProperType(VariableTree varTree, Java8InferenceContext context) {
    super(context, false);
    this.type = context.typeFactory.getAnnotatedType(varTree);
    this.qualifierVars = AnnotationMirrorMap.emptyMap();
    this.origin = null;
    this.originVariables = Collections.emptyList();
    this.upToDateVersion = 0;
    verifyType(this.type);
  }

  /**
   * Returns a number that changes whenever the instantiation (see {@link
   * Variable#getInstantiation}) of a variable that {@code variables} depend on changes. The
   * variables that {@code variables} depend on are {@code variables} themselves and, transitively,
   * the variables in the origins of their current instantiations (see {@link #originVariables}),
   * because applying instantiations to a type that contains a variable uses the variable's
   * instantiation, which is itself made from its origin.
   *
   * <p>The result is the largest stamp of those variables (see {@link
   * VariableBounds#getLastInstantiationChange}). It changes whenever one of their instantiations
   * changes, even if that change removes variables from those that {@code variables} depend on: a
   * change gets a stamp larger than every earlier one, and if no variable that {@code variables}
   * now depend on has such a stamp, then none of their instantiations has changed, so they are the
   * same variables as before.
   *
   * @param variables inference variables
   * @return a number that changes whenever the instantiation of a variable that {@code variables}
   *     depend on changes
   */
  private static long instantiationVersion(Collection<Variable> variables) {
    if (variables.isEmpty()) {
      return 0;
    }
    long version = 0;
    Set<Variable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    ArrayDeque<Variable> worklist = new ArrayDeque<>(variables);
    while (!worklist.isEmpty()) {
      Variable variable = worklist.pop();
      if (!visited.add(variable)) {
        continue;
      }
      version = Math.max(version, variable.getBounds().getLastInstantiationChange());
      ProperType instantiation = variable.getInstantiation();
      if (instantiation != null) {
        worklist.addAll(instantiation.originVariables);
      }
    }
    return version;
  }

  /**
   * Calls the {@code part} function on the origin of this type and returns the result. If this type
   * has no origin, or the part of the origin is not a proper type once instantiations are applied,
   * then the part is computed from field {@link #type} instead.
   *
   * <p>In each hierarchy of {@code primaryAnnotationHierarchies}, a part computed from the origin
   * gets the primary annotation of the part computed from {@link #type}; if that set is nonempty,
   * the part also gets the {@link #ignoreAnnotations} of the part computed from {@link #type}. See
   * {@link #withPrimaryAnnotationsOf}.
   *
   * <p>If this type has an origin, a non-null part is cached in {@link PartCache#parts} until the
   * current instantiation of a variable that {@link #originVariables} depend on (see {@link
   * #instantiationVersion}) is set, replaced, or cleared.
   *
   * @param key the kind of part
   * @param part computes the part of a type
   * @param fromType returns the part of this type computed from {@link #type}, ignoring the origin
   * @param primaryAnnotationHierarchies the top annotations of the hierarchies in which the part's
   *     primary annotations are taken from the part computed from {@link #type}
   * @return the part of this type
   */
  private @Nullable AbstractType partFromOrigin(
      PartKind key,
      Function<AbstractType, @Nullable AbstractType> part,
      Supplier<@Nullable AbstractType> fromType,
      Set<? extends AnnotationMirror> primaryAnnotationHierarchies) {
    InferenceType origin = this.origin;
    if (origin == null) {
      return fromType.get();
    }
    return getOrCompute(
        partCache().parts(),
        key,
        () -> computePartFromOrigin(origin, part, fromType, primaryAnnotationHierarchies));
  }

  /**
   * Returns a part of this type, computed from {@code origin}, or from {@link #type} if the part of
   * {@code origin} is not a proper type once instantiations are applied. See {@link
   * #partFromOrigin}.
   *
   * @param origin the origin of this type
   * @param part computes the part of a type
   * @param fromType returns the part of this type computed from {@link #type}, ignoring the origin
   * @param primaryAnnotationHierarchies the top annotations of the hierarchies in which the part's
   *     primary annotations are taken from the part computed from {@link #type}
   * @return the part of this type
   */
  private @Nullable AbstractType computePartFromOrigin(
      InferenceType origin,
      Function<AbstractType, @Nullable AbstractType> part,
      Supplier<@Nullable AbstractType> fromType,
      Set<? extends AnnotationMirror> primaryAnnotationHierarchies) {
    // Compute the part from `origin` rather than from `type`: if the result has ignored positions,
    // its origin is `originPart`, so those positions can be found.  A part computed from `type`
    // has no origin (see #create), so its ignored positions would be compared as real annotations.
    AbstractType originPart = part.apply(origin);
    if (originPart != null) {
      AbstractType result = originPart.applyInstantiations();
      if (result.isProper()) {
        if (isUpToDate()) {
          return withAnnotationsOf(
              (ProperType) result, fromType.get(), !primaryAnnotationHierarchies.isEmpty());
        }
        return primaryAnnotationHierarchies.isEmpty()
            ? result
            : withPrimaryAnnotationsOf(
                (ProperType) result, fromType.get(), primaryAnnotationHierarchies);
      }
    }
    return fromType.get();
  }

  /**
   * Returns true if no instantiation of a variable that {@link #originVariables} depend on has
   * changed since this type was last found to be up to date; see {@link #upToDateVersion}.
   *
   * @return true if {@link #type} reflects the current instantiations
   */
  private boolean isUpToDate() {
    return instantiationVersion(originVariables) == upToDateVersion;
  }

  /**
   * Returns {@code fromOrigin} with all the annotations of {@code fromType}. It keeps the origin of
   * {@code fromOrigin}, so its ignored positions can be found, and so that it is recomputed when an
   * instantiation that its origin depends on changes.
   *
   * <p>This is used when this type is up to date. Then {@link #type} holds the right annotations,
   * even at positions where applying instantiations to {@link #origin} would give different ones.
   * For example, the least upper bound of two types that ignore the annotations at the same
   * positions combines their annotations there, but it keeps the origin of only one of them (see
   * {@code InferenceFactory#withOriginOfEither}).
   *
   * @param fromOrigin a part of this type computed from this type's {@link #origin}
   * @param fromType the same part of this type computed from this type's {@link #type}, or null
   * @param ignoreAnnotationsFromType true if the result gets the {@link #ignoreAnnotations} of
   *     {@code fromType}; false if it gets that of {@code fromOrigin}
   * @return {@code fromOrigin} with the annotations of {@code fromType}, or {@code fromOrigin}
   *     itself if {@code fromType} is null or has a different Java type
   */
  private ProperType withAnnotationsOf(
      ProperType fromOrigin, @Nullable AbstractType fromType, boolean ignoreAnnotationsFromType) {
    if (fromType == null
        || !context.types.isSameType(
            (Type) fromOrigin.getJavaType(), (Type) fromType.getJavaType())) {
      return fromOrigin;
    }
    return fromOrigin.withAnnotatedType(
        fromType.getAnnotatedType(),
        ignoreAnnotationsFromType ? fromType.ignoreAnnotations : fromOrigin.ignoreAnnotations);
  }

  /**
   * Returns the cache of the parts of this type computed from {@link #origin}. If the instantiation
   * of a variable in {@link #originVariables} has changed since its contents were computed, first
   * replaces it with an empty cache.
   *
   * @return the cache of the parts of this type computed from {@link #origin}
   */
  private PartCache partCache() {
    long version = instantiationVersion(originVariables);
    PartCache cache = partCache;
    if (cache == null || cache.version() != version) {
      cache = new PartCache(version);
      partCache = cache;
    }
    return cache;
  }

  /**
   * Returns the value that {@code map} maps {@code key} to. If there is none, returns the result of
   * {@code compute}, after adding it to {@code map} if it is non-null.
   *
   * @param <K> the type of the keys of the map
   * @param <V> the type of the values of the map
   * @param map a map
   * @param key a key
   * @param compute computes a value for {@code key}
   * @return the value for {@code key}, or null if {@code map} has none and {@code compute} returns
   *     null
   */
  private static <K extends @NonNull Object, V> @Nullable V getOrCompute(
      Map<K, V> map, K key, Supplier<@Nullable V> compute) {
    // This is `Map.computeIfAbsent`, but the Nullness Checker rejects a mapping function passed to
    // `computeIfAbsent` that may return null.
    @Nullable V result = map.get(key);
    if (result == null) {
      result = compute.get();
      if (result != null) {
        map.put(key, result);
      }
    }
    return result;
  }

  /**
   * Returns {@code fromOrigin} with the primary annotations of {@code fromType} in the hierarchies
   * of {@code hierarchies}, and with the {@link #ignoreAnnotations} of {@code fromType}. In other
   * hierarchies, the primary annotations of {@code fromOrigin} are unchanged.
   *
   * @param fromOrigin a part of this type computed from this type's {@link #origin}
   * @param fromType the same part of this type computed from this type's {@link #type}, or null
   * @param hierarchies the top annotations of the hierarchies in which to copy the primary
   *     annotations of {@code fromType}
   * @return {@code fromOrigin} with the primary annotations of {@code fromType} in {@code
   *     hierarchies} and the {@link #ignoreAnnotations} of {@code fromType}, or {@code fromOrigin}
   *     itself if {@code fromType} is null
   */
  private ProperType withPrimaryAnnotationsOf(
      ProperType fromOrigin,
      @Nullable AbstractType fromType,
      Set<? extends AnnotationMirror> hierarchies) {
    if (fromType == null) {
      return fromOrigin;
    }
    // The origin's primary annotations are not this type's: they may have been changed since this
    // type was made, for example by UseOfVariable#applyInstantiations or #withAnnotatedType.
    // `fromOrigin` may be an instantiation that is stored as a bound, so copy before mutating.
    AnnotatedTypeMirror atm = fromOrigin.getAnnotatedType().deepCopy();
    IgnoredAnnotations.copyPrimaryAnnotationsInHierarchies(
        fromType.getAnnotatedType(), atm, hierarchies);
    return fromOrigin.withAnnotatedType(atm, fromType.ignoreAnnotations);
  }

  /**
   * Returns a part of this type whose content is a list of types, computed from {@link #origin} if
   * this type has one; see {@link #partFromOrigin}. If any type in the part computed from the
   * origin is not a proper type once instantiations are applied, then the whole part is computed
   * from {@link #type} instead.
   *
   * <p>In each hierarchy of {@code primaryAnnotationHierarchies}, each type in the part gets the
   * primary annotation of the corresponding type in the part computed from {@link #type}, as in
   * {@link #partFromOrigin}.
   *
   * <p>If this type has an origin, a non-null part is cached in {@link PartCache#listParts}, as in
   * {@link #partFromOrigin}. The result is a new list, which the caller may mutate.
   *
   * @param key the kind of part
   * @param part computes the part of a type
   * @param fromType returns the part of this type computed from {@link #type}, ignoring the origin
   * @param primaryAnnotationHierarchies the top annotations of the hierarchies in which the primary
   *     annotations of each type in the part are taken from the corresponding type in the part
   *     computed from {@link #type}
   * @return the part of this type
   */
  private @Nullable List<AbstractType> listPartFromOrigin(
      PartKind key,
      Function<AbstractType, @Nullable List<AbstractType>> part,
      Supplier<@Nullable List<AbstractType>> fromType,
      Set<? extends AnnotationMirror> primaryAnnotationHierarchies) {
    InferenceType origin = this.origin;
    List<AbstractType> result;
    if (origin == null) {
      result = fromType.get();
    } else {
      result =
          getOrCompute(
              partCache().listParts(),
              key,
              () ->
                  computeListPartFromOrigin(origin, part, fromType, primaryAnnotationHierarchies));
    }
    // Copy the list, because the cached list must not be mutated and because the list from
    // `fromType` might be unmodifiable.
    return result == null ? null : new ArrayList<>(result);
  }

  /**
   * Returns a part of this type whose content is a list of types, computed from {@code origin}, or
   * from {@link #type} if any type in the part computed from {@code origin} is not a proper type
   * once instantiations are applied. See {@link #listPartFromOrigin}.
   *
   * @param origin the origin of this type
   * @param part computes the part of a type
   * @param fromType returns the part of this type computed from {@link #type}, ignoring the origin
   * @param primaryAnnotationHierarchies the top annotations of the hierarchies in which the primary
   *     annotations of each type in the part are taken from the corresponding type in the part
   *     computed from {@link #type}
   * @return the part of this type
   */
  private @Nullable List<AbstractType> computeListPartFromOrigin(
      InferenceType origin,
      Function<AbstractType, @Nullable List<AbstractType>> part,
      Supplier<@Nullable List<AbstractType>> fromType,
      Set<? extends AnnotationMirror> primaryAnnotationHierarchies) {
    List<AbstractType> originPart = part.apply(origin);
    if (originPart == null) {
      return fromType.get();
    }
    List<AbstractType> result = new ArrayList<>(originPart.size());
    for (AbstractType t : originPart) {
      AbstractType r = t.applyInstantiations();
      if (!r.isProper()) {
        return fromType.get();
      }
      result.add(r);
    }
    if (isUpToDate()) {
      // See #withAnnotationsOf.
      List<AbstractType> partFromType = fromType.get();
      if (partFromType != null && partFromType.size() == result.size()) {
        for (int i = 0; i < result.size(); i++) {
          result.set(
              i,
              withAnnotationsOf(
                  (ProperType) result.get(i),
                  partFromType.get(i),
                  !primaryAnnotationHierarchies.isEmpty()));
        }
        return result;
      }
    }
    if (!primaryAnnotationHierarchies.isEmpty()) {
      List<AbstractType> partFromType = fromType.get();
      if (partFromType != null && partFromType.size() == result.size()) {
        for (int i = 0; i < result.size(); i++) {
          result.set(
              i,
              withPrimaryAnnotationsOf(
                  (ProperType) result.get(i), partFromType.get(i), primaryAnnotationHierarchies));
        }
      }
    }
    return result;
  }

  /**
   * Returns the top annotations of the hierarchies in which the bounds of this type, which is a
   * wildcard or an intersection type, have the primary annotation of this type. In other
   * hierarchies, a bound can have its own primary annotation.
   *
   * @return the top annotations of the hierarchies in which the bounds of this type have the
   *     primary annotation of this type
   */
  private AnnotationMirrorSet hierarchiesWhereBoundsSharePrimaryAnnotation() {
    // If a wildcard or an intersection type has a primary annotation in a hierarchy, then its
    // bounds have it too, as AnnotatedWildcardType and AnnotatedIntersectionType ensure.
    QualifierHierarchy qh = typeFactory.getQualifierHierarchy();
    AnnotationMirrorSet primaryAnnotations = type.getPrimaryAnnotations();
    AnnotationMirrorSet result = new AnnotationMirrorSet();
    for (AnnotationMirror top : qh.getTopAnnotations()) {
      if (qh.findAnnotationInHierarchy(primaryAnnotations, top) != null) {
        result.add(top);
      }
    }
    return result;
  }

  @Override
  public @Nullable List<AbstractType> getTypeArguments() {
    return listPartFromOrigin(
        PartKind.TYPE_ARGUMENTS,
        AbstractType::getTypeArguments,
        super::getTypeArguments,
        AnnotationMirrorSet.emptySet());
  }

  @Override
  public @Nullable AbstractType getEnclosingType() {
    return partFromOrigin(
        PartKind.ENCLOSING_TYPE,
        AbstractType::getEnclosingType,
        super::getEnclosingType,
        AnnotationMirrorSet.emptySet());
  }

  @Override
  public @Nullable AbstractType getComponentType() {
    return partFromOrigin(
        PartKind.COMPONENT_TYPE,
        AbstractType::getComponentType,
        super::getComponentType,
        AnnotationMirrorSet.emptySet());
  }

  @Override
  public @Nullable AbstractType asSuper(TypeMirror superType) {
    InferenceType origin = this.origin;
    if (origin == null) {
      return super.asSuper(superType);
    }
    // TODO: If the origin cannot be viewed as `superType` but this type can, such as an origin
    // `T[]`
    // whose `T` is instantiated to `ArrayList<U>` and a `superType` of `List<String>[]`, then the
    // result is computed from `type` and has no origin, so its ignored positions are compared as
    // real annotations.  Fixing this requires translating the origin's positions to the result's.
    return getOrCompute(
        partCache().asSuper(),
        superType,
        () ->
            computePartFromOrigin(
                origin,
                t -> t.asSuper(superType),
                () -> super.asSuper(superType),
                typeFactory.getQualifierHierarchy().getTopAnnotations()));
  }

  @Override
  public @Nullable List<AbstractType> getFunctionTypeParameterTypes() {
    return listPartFromOrigin(
        PartKind.FUNCTION_TYPE_PARAMETER_TYPES,
        AbstractType::getFunctionTypeParameterTypes,
        super::getFunctionTypeParameterTypes,
        AnnotationMirrorSet.emptySet());
  }

  @Override
  public @Nullable AbstractType getFunctionTypeReturnType() {
    return partFromOrigin(
        PartKind.FUNCTION_TYPE_RETURN_TYPE,
        AbstractType::getFunctionTypeReturnType,
        super::getFunctionTypeReturnType,
        AnnotationMirrorSet.emptySet());
  }

  @Override
  public AbstractType getWildcardLowerBound() {
    AbstractType result =
        partFromOrigin(
            PartKind.WILDCARD_LOWER_BOUND,
            AbstractType::getWildcardLowerBound,
            super::getWildcardLowerBound,
            hierarchiesWhereBoundsSharePrimaryAnnotation());
    assert result != null : "@AssumeAssertion(nullness): getWildcardLowerBound is non-null";
    return result;
  }

  @Override
  public AbstractType getWildcardUpperBound() {
    AbstractType result =
        partFromOrigin(
            PartKind.WILDCARD_UPPER_BOUND,
            AbstractType::getWildcardUpperBound,
            super::getWildcardUpperBound,
            hierarchiesWhereBoundsSharePrimaryAnnotation());
    assert result != null : "@AssumeAssertion(nullness): getWildcardUpperBound is non-null";
    return result;
  }

  @Override
  public List<AbstractType> getIntersectionBounds() {
    List<AbstractType> result =
        listPartFromOrigin(
            PartKind.INTERSECTION_BOUNDS,
            AbstractType::getIntersectionBounds,
            super::getIntersectionBounds,
            hierarchiesWhereBoundsSharePrimaryAnnotation());
    assert result != null : "@AssumeAssertion(nullness): getIntersectionBounds is non-null";
    return result;
  }

  /**
   * Asserts that {@code type} is not void, which a proper type cannot represent.
   *
   * @param type the annotated type of a proper type
   */
  private static void verifyType(AnnotatedTypeMirror type) {
    assert type.getKind() != TypeKind.VOID : "ProperType created for void type: " + type;
  }

  @Override
  public Kind getKind() {
    return Kind.PROPER;
  }

  /**
   * {@inheritDoc}
   *
   * <p>{@code type} is ignored, because the Java type of a proper type is the underlying type of
   * its annotated type. (Callers such as {@link AbstractType#getErased()} do not always pass {@code
   * atm.getUnderlyingType()} as {@code type}.)
   */
  @Override
  public AbstractType create(AnnotatedTypeMirror atm, boolean ignoreAnnotations) {
    // TODO: The result has no origin, so the annotations at positions of `atm` that come from
    // ignored positions of this type are compared as real annotations.  AbstractType#capture,
    // #replaceTypeArgs, #getMostSpecificArrayType, and #getTypeVarUpperBound create their results
    // with this method.  Capture conversion replaces a wildcard by a captured type variable, so the
    // origin would have to record ignored positions in the bounds of captured type variables.
    return new ProperType(atm, qualifierVars, context, ignoreAnnotations);
  }

  /**
   * If this is a primitive type, then the proper type corresponding to its wrapper is returned.
   * Otherwise, this object is returned.
   *
   * @return the proper type that is the wrapper type for this type, or this if no such wrapper
   *     exists
   */
  public ProperType boxType() {
    if (getJavaType().getKind().isPrimitive()) {
      return new ProperType(
          typeFactory.getBoxedType((AnnotatedPrimitiveType) getAnnotatedType()),
          context,
          ignoreAnnotations);
    }
    return this;
  }

  /**
   * Determines whether {@code this} is a subtype of {@code superType}.
   *
   * @param superType super type
   * @return if {@code this} is a subtype of {@code superType}, then return {@link
   *     ConstraintSet#TRUE}; otherwise, a false bound is returned
   */
  public ReductionResult isSubType(ProperType superType) {
    TypeMirror subJavaType = getJavaType();
    TypeMirror superJavaType = superType.getJavaType();

    // The bounds of the TypeMirror of a captured type variable can mention inference variables
    // that substitution has not replaced by their instantiations:  InferenceFactory#getSubsTypeArgs
    // replaces them only in the bounds of the fresh type variables that resolution creates.  So
    // also compare the erased types, which this method obtains from the AnnotatedTypeMirrors.
    TypeMirror subErasedJavaType = this.getErased().getJavaType();
    TypeMirror superErasedJavaType = superType.getErased().getJavaType();

    if (context.typeFactory.types.isAssignable(subJavaType, superJavaType)
        || context.typeFactory.types.isAssignable(subErasedJavaType, superErasedJavaType)) {
      return checkAnnotationSubtype(superType);
    } else {
      return ConstraintSet.FALSE;
    }
  }

  /**
   * Determines whether {@code this} is an unchecked subtype of {@code superType}.
   *
   * @param superType super type
   * @return if {@code this} is an unchecked subtype of {@code superType}, then return {@link
   *     ConstraintSet#TRUE}; otherwise, a false bound is returned
   */
  public ReductionResult isSubTypeUnchecked(ProperType superType) {
    TypeMirror subType = getJavaType();
    TypeMirror superJavaType = superType.getJavaType();

    if (context.types.isSubtypeUnchecked((Type) subType, (Type) superJavaType)) {
      return checkAnnotationSubtype(superType);
    } else {
      return ConstraintSet.FALSE;
    }
  }

  /**
   * Returns true if unchecked conversion is necessary for {@code this} to be compatible with {@code
   * target} in a loose invocation context (JLS 5.3). Ignores annotations.
   *
   * @param target the target type
   * @return true if unchecked conversion is necessary for {@code this} to be compatible with {@code
   *     target}
   */
  public boolean needsUncheckedConversionTo(ProperType target) {
    return TypesUtils.needsUncheckedConversion(getJavaType(), target.getJavaType(), context.env);
  }

  /**
   * Determines whether {@code this} is assignable to {@code superType}.
   *
   * @param superType super type
   * @return if {@code this} is assignable to {@code superType}, then return {@link
   *     ConstraintSet#TRUE}; otherwise, a false bound is returned
   */
  public ReductionResult isAssignable(ProperType superType) {
    TypeMirror subType = getJavaType();
    TypeMirror superJavaType = superType.getJavaType();

    if (context.types.isAssignable((Type) subType, (Type) superJavaType)) {
      return checkAnnotationSubtype(superType);
    } else {
      return ConstraintSet.FALSE;
    }
  }

  /**
   * Returns {@link ConstraintSet#TRUE} if {@code this} and {@code other} have the same annotations,
   * except at positions where either type's annotations are ignored (see {@link
   * IgnoredAnnotations#replaceIgnoredForEquality}); otherwise, returns {@link
   * ConstraintSet#TRUE_ANNO_FAIL}.
   *
   * <p>Neither type is permitted to be an uncaptured wildcard: the type hierarchy compares a
   * wildcard's {@code extends} bound against the other type, which for a lower-bounded wildcard is
   * not the bound that holds its qualifiers.
   *
   * <p>The type hierarchy compares a polymorphic qualifier as though it were concrete, so it
   * reports a conflict with every qualifier that the polymorphic qualifier could be instantiated
   * to; see {@link AbstractQualifier#isUnsolvedPolymorphic} for why inference cannot solve for the
   * qualifier instead. If the comparison fails, it is therefore retried on copies in which each
   * polymorphic qualifier has been replaced by the qualifier it is compared against; see {@link
   * Java8InferenceContext#replacePolymorphicQualifiers}. The retry suppresses only the positions
   * and qualifier hierarchies that a polymorphic qualifier occupies, so a conflict at another type
   * argument, or one in another qualifier hierarchy, is still reported.
   *
   * @param other the type to compare against; its Java type must be the same as that of {@code
   *     this}
   * @return {@link ConstraintSet#TRUE} if the non-ignored annotations of {@code this} and {@code
   *     other} are the same; otherwise {@link ConstraintSet#TRUE_ANNO_FAIL}
   */
  public ConstraintSet checkAnnotationEquality(ProperType other) {
    if (IgnoredAnnotations.noAnnotationsToCompare(this, other)) {
      return ConstraintSet.TRUE;
    }
    ReplacedTypes compared =
        IgnoredAnnotations.replaceIgnoredForEquality(
            this, other, typeFactory.getQualifierHierarchy(), context.modelTypes);
    AnnotatedTypeMirror thisATM = compared.type1();
    AnnotatedTypeMirror otherATM = compared.type2();
    // Compare using the type hierarchy in both directions rather than AnnotatedTypeMirror#equals,
    // which requires the underlying types to be the same object.  Compare the type arguments of
    // enclosing types too, which the type hierarchy does not.
    if (context.areMutualSubtypesIncludingEnclosingTypes(thisATM, otherATM)) {
      return ConstraintSet.TRUE;
    }
    // Scan for a polymorphic qualifier only now: when the annotations match, the result is the
    // same either way, and the scan is the more expensive of the two tests.
    if (context.hasPolymorphicQualifier(thisATM) || context.hasPolymorphicQualifier(otherATM)) {
      ReplacedTypes replaced = context.replacePolymorphicQualifiers(thisATM, otherATM);
      if (context.areMutualSubtypesIncludingEnclosingTypes(replaced.type1(), replaced.type2())) {
        return ConstraintSet.TRUE;
      }
    }
    return ConstraintSet.TRUE_ANNO_FAIL;
  }

  @Override
  public boolean equals(@Nullable Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }

    ProperType that = (ProperType) o;
    if (!sameInferenceProblem(that)) {
      return false;
    }
    // Two types with different qualifierVars have different qualifiers, as getQualifiers() shows.
    if (!qualifierVars.equals(that.qualifierVars)) {
      return false;
    }
    // The origin determines which positions are ignored, so two types with the same annotations but
    // different origins are not interchangeable.
    if (!Objects.equals(origin, that.origin)) {
      return false;
    }

    // Comparing the annotated types also compares the Java types: AnnotatedTypeMirror#equals
    // requires the underlying types to be the same object, and the Java type of a proper type is
    // the underlying type of its annotated type.
    //
    // AnnotatedTypeMirror#equals does not compare enclosing types, so compare them separately.
    // Otherwise, a set of bounds would reject a bound that differs from a stored one only in the
    // type arguments of an enclosing type, as in `Outer<@NonNull String>.Inner` and
    // `Outer<@Nullable String>.Inner`, and that bound would produce no constraints.  The comparison
    // of the enclosing types compares the bounds of each wildcard within them too, because the type
    // hierarchy does not distinguish `Outer<List<? super @NonNull String>>` from `Outer<List<?
    // super @Nullable String>>`.  The enclosing types are compared only if the rest is equal,
    // because the comparison uses the type hierarchy.
    //
    // The remaining fields are not compared: originVariables is determined by origin, and
    // upToDateVersion, partCache, and refreshing only record work already done or in progress.
    return type.equals(that.type)
        && context.enclosingTypesAndWildcardBoundsAreMutualSubtypes(type, that.type);
  }

  @Override
  public int hashCode() {
    // This is Objects.hash() expanded, to avoid allocating an array and boxing.  This method is
    // hot: inference puts these types in hash sets and rebuilds those sets repeatedly.
    int result = 31 + inferenceProblemHashCode();
    result = 31 * result + Objects.hashCode(qualifierVars);
    result = 31 * result + Objects.hashCode(type);
    // Hashing only whether there is an origin, rather than the origin itself, is cheaper and is
    // consistent with #equals.
    result = 31 * result + Boolean.hashCode(origin == null);
    return 31 * result + Kind.PROPER.hashCode();
  }

  @Override
  public TypeMirror getJavaType() {
    return type.getUnderlyingType();
  }

  @Override
  public AnnotatedTypeMirror getAnnotatedType() {
    return type;
  }

  @Override
  public boolean isObject() {
    return TypesUtils.isObject(getJavaType());
  }

  @Override
  public Collection<Variable> getInferenceVariables() {
    return Collections.emptyList();
  }

  /**
   * {@inheritDoc}
   *
   * <p>A proper type has no inference variables, so this method returns this type. An exception is
   * when this type has an {@link #origin} and the instantiation of a variable that {@link
   * #originVariables} depend on (see {@link #instantiationVersion}) has changed since this type was
   * made. Then it returns the origin with the current instantiations applied and with this type's
   * primary annotations, or this type if that result is the same as this type.
   */
  @Override
  public ProperType applyInstantiations() {
    InferenceType origin = this.origin;
    if (origin == null) {
      return this;
    }
    if (refreshing) {
      // An F-bounded variable's instantiation can contain the variable itself, so applying
      // instantiations to `origin` can call this method on this type again.  This type has not
      // yet been brought up to date, so record that a stale type was read.
      refreshState.get().staleReentrantReads.add(this);
      return this;
    }
    if (instantiationVersion(originVariables) == upToDateVersion) {
      return this;
    }
    RefreshState state = refreshState.get();
    refreshing = true;
    state.refreshDepth++;
    try {
      return refresh(origin, state);
    } finally {
      refreshing = false;
      state.refreshDepth--;
      if (state.refreshDepth == 0) {
        state.staleReentrantReads.clear();
      }
    }
  }

  /**
   * Returns {@code origin} with the current instantiations applied and with this type's primary
   * annotations, or this type if that result is the same as this type. See {@link
   * #applyInstantiations}.
   *
   * <p>Applying instantiations to {@code origin} can read a type that is itself being brought up to
   * date, which supplies its stale annotations (see {@link RefreshState#staleReentrantReads}). If
   * it read a type other than this one, then the result is not recorded as up to date, so that a
   * later call of {@link #applyInstantiations} brings it up to date again; otherwise, a type made
   * from the stale annotations would be recorded as reflecting the current instantiations.
   *
   * @param origin the origin of this type
   * @param state the state of the calls of this method in progress on the current thread
   * @return {@code origin} with the current instantiations applied, or this type
   */
  @SuppressWarnings("interning:not.interned") // Checking for exact object.
  private ProperType refresh(InferenceType origin, RefreshState state) {
    List<ProperType> staleReentrantReads = state.staleReentrantReads;
    int firstRead = staleReentrantReads.size();
    AbstractType result = origin.applyInstantiations();
    boolean readThisStale = false;
    boolean readOtherStale = false;
    for (int i = firstRead; i < staleReentrantReads.size(); i++) {
      if (staleReentrantReads.get(i) == this) {
        readThisStale = true;
      } else {
        readOtherStale = true;
      }
    }
    if (!result.isProper()) {
      return this;
    }
    ProperType properResult = (ProperType) result;
    // No ignored position of `origin` affects the primary annotations of this type, so they are
    // still right, and they may differ from those of `origin` if resolution set them; see
    // Resolution#lubOfLowerBounds.  `result` is a new type, so its annotated type may be mutated.
    AnnotatedTypeMirror resultATM = properResult.getAnnotatedType();
    QualifierHierarchy qh = typeFactory.getQualifierHierarchy();
    if (type.getKind() == TypeKind.WILDCARD && resultATM.getKind() == TypeKind.WILDCARD) {
      copyWildcardPrimaryAnnotations(type, resultATM, qh);
    } else {
      IgnoredAnnotations.copyPrimaryAnnotations(type, resultATM, qh);
    }
    if (properResult.origin != null && isSameAnnotatedType(resultATM, type)) {
      // Nothing that this type depends on has changed.  Returning this type, rather than an
      // equal new one, tells the caller so; otherwise, two variables whose instantiations contain
      // each other would make each other change forever.  isSameAnnotatedType compares every
      // position, including those in enclosing types, so a stale annotation is not kept.  That
      // stricter comparison still converges: once the instantiations stop changing, applying them
      // to `origin` gives the same annotations each time, so the comparison succeeds.
      //
      // If applying instantiations to `origin` reached this type again, then #applyInstantiations
      // returned this type there, unchanged.  The result equals this type, so this type is a fixed
      // point: applying the instantiations again, with this type in place of itself, gives this
      // type again.  So the result is up to date even then.
      //
      // If it reached another type that was being brought up to date, though, then the result was
      // made from that type's stale annotations, so it is not recorded as up to date.
      if (!readOtherStale) {
        upToDateVersion = instantiationVersion(originVariables);
      }
      return this;
    }
    ProperType refreshed =
        new ProperType(
            resultATM,
            qualifierVars,
            context,
            ignoreAnnotations,
            properResult.origin,
            properResult.originVariables);
    if (readThisStale || readOtherStale) {
      // The result was made from stale annotations; it differs from this type, so even this
      // type's own stale annotations need not be a fixed point.
      refreshed.upToDateVersion = NOT_UP_TO_DATE;
    }
    return refreshed;
  }

  /**
   * Gives the wildcard {@code target} the primary annotations of the wildcard {@code source}, in
   * each hierarchy in which {@code source} has a primary annotation. In other hierarchies, {@code
   * target} has no primary annotation, and its bounds are unchanged.
   *
   * <p>Unlike {@link IgnoredAnnotations#copyPrimaryAnnotations}, this does not copy the effective
   * annotation of a wildcard that has no primary annotation. That annotation comes from the
   * wildcard's extends bound, which can contain uses of inference variables. Making it a primary
   * annotation of {@code target} would overwrite the bounds of {@code target}, which hold the
   * current instantiations, with annotations from old ones.
   *
   * @param source a wildcard whose primary annotations to copy
   * @param target a wildcard whose primary annotations to replace; side-effected by this method
   * @param qh the qualifier hierarchy
   */
  private static void copyWildcardPrimaryAnnotations(
      AnnotatedTypeMirror source, AnnotatedTypeMirror target, QualifierHierarchy qh) {
    for (AnnotationMirror top : qh.getTopAnnotations()) {
      AnnotationMirror anno = source.getPrimaryAnnotationInHierarchy(top);
      if (anno != null) {
        target.replaceAnnotation(anno);
      } else {
        target.removePrimaryAnnotationInHierarchy(top);
      }
    }
  }

  /**
   * Returns the type that this type was made from by applying instantiations, if at least one of
   * those instantiations ignores annotations; otherwise, null. See {@link #origin}.
   *
   * @return the type that this type was made from, or null
   */
  @Override
  public @Nullable InferenceType getOrigin() {
    return origin;
  }

  @Override
  public Collection<Variable> getOriginInferenceVariables() {
    return Collections.unmodifiableCollection(originVariables);
  }

  /**
   * Returns true if {@code a} and {@code b} have the same Java type, each is a subtype of the
   * other, as is each pair of their corresponding enclosing types, ignoring the primary annotations
   * of the enclosing types (see {@link
   * Java8InferenceContext#areMutualSubtypesIncludingEnclosingTypes}), and they have the same
   * primary annotations at every position (see {@link
   * IgnoredAnnotations#samePrimaryAnnotationsAtEveryPosition}). The last condition does compare the
   * primary annotations of the enclosing types and of the positions within them. Unlike {@link
   * AnnotatedTypeMirror#equals}, which {@link #equals} uses, this does not require the underlying
   * Java types to be the same object, so it can compare types made by separate applications of
   * instantiations. It compares only annotated types, not the other fields that {@link #equals}
   * compares, such as {@link #origin}.
   *
   * @param a an annotated type
   * @param b an annotated type
   * @return true if {@code a} and {@code b} have the same Java type, each is a subtype of the
   *     other, as is each pair of their corresponding enclosing types, and they have the same
   *     primary annotations at every position, including the enclosing types
   */
  private boolean isSameAnnotatedType(AnnotatedTypeMirror a, AnnotatedTypeMirror b) {
    return context.types.isSameType((Type) a.getUnderlyingType(), (Type) b.getUnderlyingType())
        && context.areMutualSubtypesIncludingEnclosingTypes(a, b)
        && IgnoredAnnotations.samePrimaryAnnotationsAtEveryPosition(
            a, b, typeFactory.getQualifierHierarchy(), context.modelTypes);
  }

  /**
   * Returns a copy of this type that has:
   *
   * <ul>
   *   <li>the same {@link #origin} (unlike {@link #create}),
   *   <li>the same {@link #upToDateVersion},
   *   <li>an annotated type that is a deep copy of this type's, and
   *   <li>the same {@link #ignoreAnnotations}.
   * </ul>
   *
   * <p>A caller is permitted to mutate only the primary annotations of the copy's annotated type,
   * or of its bounds if it is a type variable; see {@link #partFromOrigin} and {@link
   * IgnoredAnnotations#copyPrimaryAnnotations}.
   *
   * @return a copy of this type
   */
  public ProperType copy() {
    return withAnnotatedType(type.deepCopy(), ignoreAnnotations);
  }

  /**
   * Returns a copy of this type that has:
   *
   * <ul>
   *   <li>the same {@link #origin},
   *   <li>the same {@link #upToDateVersion},
   *   <li>{@code atm} as its annotated type, and
   *   <li>{@code ignoreAnnotations} as its {@link #ignoreAnnotations}.
   * </ul>
   *
   * <p>{@code atm} must have the same Java type as this type, and the same annotations except in
   * these places:
   *
   * <ul>
   *   <li>its primary annotations, or those of its bounds if it is a type variable (see {@link
   *       #partFromOrigin} and {@link IgnoredAnnotations#copyPrimaryAnnotations}), and
   *   <li>the ignored positions of this type (see {@link IgnoredAnnotations}). For example, the
   *       least upper bound of two types that both ignore the annotations at a position combines
   *       their annotations there, and keeps the origin of one of them (see {@code
   *       InferenceFactory#withOriginOf}). A part of such a type, computed by {@link
   *       #withAnnotationsOf}, likewise gets the annotations of the corresponding part of {@link
   *       #type}.
   * </ul>
   *
   * <p>The copy keeps the origin, because the origin has a use of a variable at each ignored
   * position of {@code atm}, as it does at each ignored position of this type. The copy keeps the
   * version too, so it is up to date exactly when this type is. Once an instantiation that the
   * origin depends on changes, {@link #applyInstantiations} applies instantiations to the origin
   * again, which replaces the annotations at the ignored positions by those of the current
   * instantiations; see the TODO in {@code InferenceFactory#withOriginOfEither}.
   *
   * @param atm an annotated type with the same Java type as this type, whose annotations differ
   *     from this type's only in its primary annotations (or those of its bounds, if it is a type
   *     variable) and at the ignored positions of this type
   * @param ignoreAnnotations true if the primary annotations of {@code atm} should be ignored
   * @return a copy of this type whose annotated type is {@code atm}
   */
  ProperType withAnnotatedType(AnnotatedTypeMirror atm, boolean ignoreAnnotations) {
    ProperType result =
        new ProperType(atm, qualifierVars, context, ignoreAnnotations, origin, originVariables);
    result.upToDateVersion = upToDateVersion;
    return result;
  }

  /**
   * Returns a copy of this type (see {@link #copy}) in which {@code annos} replace the primary
   * annotations in their hierarchies. The primary annotations in other hierarchies are unchanged.
   *
   * <p>The copy ignores annotations (see {@link AbstractType#ignoreAnnotations}) if {@code
   * forceIgnore} is true, or if this type ignores annotations and {@code annos} do not cover every
   * qualifier hierarchy, because then some of the copy's primary annotations are still ones that
   * should be ignored. Otherwise, the copy's primary annotations are all from {@code annos}, so
   * they are not ignored.
   *
   * @param annos the primary annotations to use, at most one per hierarchy
   * @param forceIgnore true if the copy should ignore annotations even if {@code annos} cover every
   *     qualifier hierarchy
   * @return a copy of this type in which {@code annos} replace the primary annotations in their
   *     hierarchies
   */
  public ProperType withPrimaryAnnotationsReplaced(
      Set<? extends AnnotationMirror> annos, boolean forceIgnore) {
    AnnotatedTypeMirror atm = type.deepCopy();
    atm.replaceAnnotations(annos);
    int numHierarchies = context.typeFactory.getQualifierHierarchy().getTopAnnotations().size();
    // TODO: When `annos` cover some but not all hierarchies, the copy ignores its primary
    // annotations in every hierarchy, including those of `annos`, which were written explicitly.
    // For example, equality against another type then copies the other type's annotations in the
    // hierarchies of `annos` too, hiding a mismatch there.  Fixing this requires
    // AbstractType#ignoreAnnotations to record the hierarchies in which primary annotations are
    // ignored, rather than being a single boolean.
    boolean ignore = forceIgnore || (ignoreAnnotations && annos.size() < numHierarchies);
    return withAnnotatedType(atm, ignore);
  }

  @Override
  public Set<AbstractQualifier> getQualifiers() {
    return AbstractQualifier.create(
        getAnnotatedType().getPrimaryAnnotations(), qualifierVars, context);
  }

  @Override
  public String toString() {
    return type.toString();
  }
}
