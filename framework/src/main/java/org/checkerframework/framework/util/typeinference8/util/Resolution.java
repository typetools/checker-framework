package org.checkerframework.framework.util.typeinference8.util;

import com.sun.source.tree.ExpressionTree;
import com.sun.tools.javac.code.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.typeinference8.bound.BoundSet;
import org.checkerframework.framework.util.typeinference8.types.AbstractQualifier;
import org.checkerframework.framework.util.typeinference8.types.AbstractType;
import org.checkerframework.framework.util.typeinference8.types.CaptureVariable;
import org.checkerframework.framework.util.typeinference8.types.Dependencies;
import org.checkerframework.framework.util.typeinference8.types.ProperType;
import org.checkerframework.framework.util.typeinference8.types.Variable;
import org.checkerframework.framework.util.typeinference8.types.VariableBounds;
import org.checkerframework.framework.util.typeinference8.types.VariableBounds.BoundKind;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.BugInCF;

/**
 * Resolution finds an instantiation for each variable in a given set of variables. It does this
 * using all the bounds on a variable. Because a bound on a variable might be another unresolved
 * variable, the order in which the variables are resolved must be computed before resolution. If
 * the set of variables contains any captured variables, then a different resolution algorithm is
 * used. If a set of variables does not contain a captured variable, but the resolution fails, then
 * the resolution algorithm for captured variables is used.
 *
 * <p>Resolution is discussed in <a
 * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.4">JLS Section
 * 18.4</a>.
 *
 * <p>The entry points are the static methods {@link #resolve(Collection, BoundSet,
 * Java8InferenceContext)}, {@link #resolve(Variable, BoundSet, Java8InferenceContext)}, and {@link
 * #resolveWithFreshTypeVariablesOnly}, which create {@link Resolution} objects that actually
 * perform the resolution. {@link #resolveWithFreshTypeVariablesOnly} always uses the resolution
 * algorithm for captured variables.
 */
public final class Resolution {

  /**
   * Instantiates a set of variables, {@code as}.
   *
   * <p>This method removes from {@code as} every variable that already has an instantiation.
   *
   * @param as the set of variables to resolve; this method removes elements from it
   * @param boundSet the bound set that includes {@code as}
   * @param context Java8InferenceContext
   * @return bound set where {@code as} have instantiations
   */
  public static BoundSet resolve(
      Collection<Variable> as, BoundSet boundSet, Java8InferenceContext context) {
    return resolve(as, boundSet, context, false);
  }

  /**
   * Instantiates a set of variables, {@code as}. Unlike {@link #resolve(Collection, BoundSet,
   * Java8InferenceContext)}, this never instantiates a variable from its proper lower or upper
   * bounds. As JLS 18.5.5 specifies, it skips directly to the resolution step that introduces fresh
   * type variables.
   *
   * <p>This method removes from {@code as} every variable that already has an instantiation.
   *
   * @param as the set of variables to resolve; this method removes elements from it
   * @param boundSet the bound set that includes {@code as}
   * @param context the inference context
   * @return bound set where {@code as} have instantiations
   */
  public static BoundSet resolveWithFreshTypeVariablesOnly(
      Collection<Variable> as, BoundSet boundSet, Java8InferenceContext context) {
    return resolve(as, boundSet, context, true);
  }

  /**
   * Like {@link #resolve(Collection, BoundSet, Java8InferenceContext)}, but if {@code
   * freshTypeVariablesOnly} is true, skips directly to the resolution step that introduces fresh
   * type variables and never instantiates a variable from its proper lower or upper bounds (JLS
   * 18.5.5).
   *
   * <p>This method removes from {@code as} every variable that already has an instantiation.
   *
   * @param as the set of variables to resolve; this method removes elements from it
   * @param boundSet the bound set that includes {@code as}
   * @param context the inference context
   * @param freshTypeVariablesOnly if true, skip directly to the resolution step that introduces
   *     fresh type variables; if false, first try to instantiate each variable from its proper
   *     lower or upper bounds
   * @return bound set where {@code as} have instantiations
   */
  private static BoundSet resolve(
      Collection<Variable> as,
      BoundSet boundSet,
      Java8InferenceContext context,
      boolean freshTypeVariablesOnly) {
    List<Variable> originalAs = new ArrayList<>(as);

    // Remove any variables that already have instantiations
    List<Variable> resolvedVars = boundSet.getInstantiatedVariables();
    as.removeAll(resolvedVars);
    if (as.isEmpty()) {
      return resolveIgnoredAnnotations(
          withDependenciesIfIgnoring(originalAs, boundSet), boundSet, context);
    }
    // Calculate the dependencies between variables. (A variable depends on another if it is
    // included in one of its bounds.)
    Dependencies dependencies = boundSet.getDependencies();
    Queue<Variable> unresolvedVars = new ArrayDeque<>(as);
    for (Variable var : as) {
      for (Variable dep : dependencies.get(var)) {
        if (!unresolvedVars.contains(dep)) {
          unresolvedVars.add(dep);
        }
      }
    }

    // Any variable on which `originalAs` depends may have an instantiation that ignores
    // annotations: one resolved below, or one that incorporation already gave an instantiation.
    // So this method passes all of them to resolveIgnoredAnnotations.

    // Remove any variables that already have instantiations
    unresolvedVars.removeAll(resolvedVars);
    if (unresolvedVars.isEmpty()) {
      return resolveIgnoredAnnotations(
          withOriginDependencies(originalAs, dependencies), boundSet, context);
    }

    // Resolve the variables
    Resolution resolution = new Resolution(context, dependencies, freshTypeVariablesOnly);
    boundSet = resolution.resolve(boundSet, unresolvedVars);
    checkNoFalse(boundSet, "after resolving", as);
    // This method calls withOriginDependencies after resolution, which can give a variable an
    // instantiation that has an origin.
    return resolveIgnoredAnnotations(
        withOriginDependencies(originalAs, dependencies), boundSet, context);
  }

  /**
   * Instantiates the variable {@code a}.
   *
   * @param a the variable to resolve
   * @param boundSet the bound set that includes {@code a}
   * @param context Java8InferenceContext
   * @return bound set where {@code a} is instantiated
   */
  public static BoundSet resolve(Variable a, BoundSet boundSet, Java8InferenceContext context) {
    if (a.getBounds().hasInstantiation()) {
      return resolveIgnoredAnnotations(
          withDependenciesIfIgnoring(Collections.singletonList(a), boundSet), boundSet, context);
    }
    Dependencies dependencies = boundSet.getDependencies();

    LinkedHashSet<Variable> unresolvedVars = new LinkedHashSet<>();
    unresolvedVars.add(a);
    Resolution resolution = new Resolution(context, dependencies, false);
    boundSet = resolution.resolveSmallestSet(unresolvedVars, boundSet);
    checkNoFalse(boundSet, "after resolving", unresolvedVars);
    // Resolving `a` can also resolve the variables on which it depends, and give any of them an
    // instantiation that ignores annotations.
    return resolveIgnoredAnnotations(
        withOriginDependencies(Collections.singletonList(a), dependencies), boundSet, context);
  }

  /**
   * Returns {@code vars} and the variables on which they depend (see {@link
   * #withOriginDependencies}), if a variable of {@code boundSet} has an instantiation that ignores
   * annotations (see {@link AbstractType#ignoreAnnotations}); otherwise, returns {@code vars}.
   * Computing the dependencies has the side effect described in {@link
   * BoundSet#getDependencies(Collection)}.
   *
   * @param vars variables of {@code boundSet}
   * @param boundSet a bound set
   * @return {@code vars} and the variables on which they depend, or {@code vars}
   */
  private static List<Variable> withDependenciesIfIgnoring(List<Variable> vars, BoundSet boundSet) {
    // Computing the dependencies is expensive, and resolveIgnoredAnnotations does nothing to a
    // variable whose instantiation does not ignore annotations.
    for (Variable var : boundSet.getInstantiatedVariables()) {
      ProperType instantiation = var.getInstantiation();
      if (instantiation != null && instantiation.ignoreAnnotations) {
        return withOriginDependencies(vars, boundSet.getDependencies());
      }
    }
    return vars;
  }

  /**
   * Returns {@code vars} and the variables on which they depend, for the purpose of {@link
   * #resolveIgnoredAnnotations}. That includes the variables in {@code dependencies}, and also,
   * transitively, the variables contained by the origins of their proper lower bounds, by their
   * EQUAL bounds that ignore annotations, and by their instantiations (see {@link
   * #lowerBoundOriginVariables} and {@link #instantiationOriginVariables}).
   *
   * <p>A bound that is a proper type has no inference variables, so {@code dependencies} omits the
   * variables of its origin; but their instantiations determine the annotations at its ignored
   * positions, so {@link #resolveIgnoredAnnotations} must repair those instantiations too. The
   * result omits a variable that only the origin of some other bound contains, such as an upper
   * bound, because {@link #resolveIgnoredAnnotations} reads no other bound. This method does not
   * add the origin dependencies to {@code dependencies}, which resolution of the Java types uses.
   *
   * @param vars a list of variables
   * @param dependencies the dependencies between {@code vars} and other variables
   * @return {@code vars} and the variables on which they depend, including through origins
   */
  private static List<Variable> withOriginDependencies(
      List<Variable> vars, Dependencies dependencies) {
    LinkedHashSet<Variable> result = new LinkedHashSet<>(dependencies.get(vars));
    Queue<Variable> worklist = new ArrayDeque<>(result);
    while (!worklist.isEmpty()) {
      Variable var = worklist.remove();
      List<Variable> originVars = new ArrayList<>(lowerBoundOriginVariables(var));
      originVars.addAll(instantiationOriginVariables(var));
      for (Variable originVar : originVars) {
        if (result.add(originVar)) {
          worklist.add(originVar);
        }
      }
    }
    return new ArrayList<>(result);
  }

  /**
   * Returns the variables contained by the origins (see {@link
   * AbstractType#getOriginInferenceVariables}) by the proper lower bounds of {@code var}, and by
   * its EQUAL bounds that ignore annotations. {@link #resolveIgnoredAnnotations} computes the
   * replacement for the instantiation of {@code var} from those bounds, so the instantiations of
   * these variables determine the annotations at the ignored positions of the replacement.
   *
   * @param var a variable
   * @return the variables that the origins of the lower bounds of {@code var} contain
   */
  private static Set<Variable> lowerBoundOriginVariables(Variable var) {
    Set<Variable> result = new LinkedHashSet<>();
    for (ProperType bound : var.getBounds().findProperLowerAndIgnoringEqualBounds()) {
      result.addAll(bound.getOriginInferenceVariables());
    }
    return result;
  }

  /**
   * Returns the variables contained by the origin (see {@link
   * AbstractType#getOriginInferenceVariables}) of the instantiation of {@code var}, or the empty
   * collection if {@code var} has no instantiation. Applying instantiations to a type whose origin
   * contains {@code var} reads the instantiation of {@code var}, so the instantiations of these
   * variables determine the annotations at the ignored positions of the result.
   *
   * @param var a variable
   * @return the variables that the origin of the instantiation of {@code var} contains
   */
  private static Collection<Variable> instantiationOriginVariables(Variable var) {
    ProperType instantiation = var.getInstantiation();
    return instantiation == null
        ? Collections.emptyList()
        : instantiation.getOriginInferenceVariables();
  }

  /**
   * For each variable in {@code vars} whose instantiation's primary annotations are ignored (see
   * {@link AbstractType#ignoreAnnotations}), adds the bound {@code var = t}, where {@code t} is the
   * supertype, whose Java type is the instantiation's, of the {@link #lubOfLowerBounds} of the
   * variable's proper lower bounds (see {@link #asSupertype}). If the variable has no proper lower
   * bound, or there is no such supertype, then {@code t} is {@link #lubOfLowerBounds} of {@link
   * org.checkerframework.framework.util.typeinference8.types.VariableBounds#findProperLowerAndIgnoringEqualBounds},
   * and no bound is added if the Java type of {@code t} is not that of the instantiation. Before
   * this method computes {@code t} for a variable that depends on another variable in {@code vars}
   * whose instantiation ignores annotations (see {@link #ignoringInDependencyOrder}), it
   * incorporates any new bounds, so that {@code t} reflects the new instantiations. It incorporates
   * the new bounds again at the end.
   *
   * <p>If the primary annotations of {@code t} are not ignored, then it replaces the instantiation,
   * and incorporation applies {@code t} wherever the old instantiation was applied.
   *
   * @param vars variables, each of which has an instantiation
   * @param boundSet the bound set that includes {@code vars}
   * @param context the context
   * @return {@code boundSet}, with the new bounds incorporated
   */
  private static BoundSet resolveIgnoredAnnotations(
      List<Variable> vars, BoundSet boundSet, Java8InferenceContext context) {
    // The variables to which this method has added a bound, or whose instantiation it has changed,
    // since it last incorporated the bound set.
    Set<Variable> changed = new HashSet<>();
    // TODO: Within a cycle of variables that depend on each other (see ignoringInDependencyOrder),
    // the member processed first computes its new instantiation from the instantiations of the
    // other members before they are replaced, so it can keep an annotation at an ignored position
    // of one of them.  If that new instantiation has no origin, then incorporation never refreshes
    // it, and a variable that depends on the cycle reads it.  Processing the cycle again does not
    // help, because that member's instantiation no longer ignores annotations, and a bound set
    // cannot replace the EQUAL bound that this method added.  Fixing this requires computing the
    // new instantiations of a cycle's members together, or removing and recomputing the bounds
    // that this method added for the cycle until they reach a fixed point.
    for (Map.Entry<Variable, Set<Variable>> entry : ignoringInDependencyOrder(vars).entrySet()) {
      Variable var = entry.getKey();
      // Do not test whether `changed` contains a direct dependency of `var`.  If the direct
      // dependency is in a cycle, then `changed` might contain only another member of the cycle,
      // because processing a member of the cycle can clear `changed`.
      if (!changed.isEmpty() && !entry.getValue().isEmpty()) {
        // The new instantiation of a variable earlier in the order reaches the lower bounds of
        // `var` only through incorporation.  A lower bound's origin can contain a variable, not in
        // the order, whose instantiation has an origin that contains the earlier one.  Applying
        // instantiations to that lower bound uses the stored instantiation of the variable in its
        // origin (see the TODO in ProperType#applyInstantiations), and only incorporation
        // refreshes that instantiation.  So incorporate before reading the lower bounds of `var`;
        // otherwise, its new instantiation might keep an annotation from an old one, and nothing
        // would ever refresh a new instantiation that has no origin.
        boundSet.reachFixedPoint();
        checkNoFalse(boundSet, "while resolving ignored annotations of", vars);
        changed.clear();
      }
      ProperType instantiation = var.getInstantiation();
      if (instantiation == null || !instantiation.ignoreAnnotations) {
        continue;
      }
      // The instantiation gives only the variable's Java type: its annotations say nothing about
      // the variable's, because they were related to an explicit annotation on a use of the
      // variable.  Every lower bound is a subtype of that Java type, so `t` is too.
      ProperType t = null;
      Set<ProperType> lowerBounds = var.getBounds().findProperLowerBounds();
      if (!lowerBounds.isEmpty()) {
        t =
            asSupertype(
                lubOfLowerBounds(var, lowerBounds, false, context),
                instantiation.getJavaType(),
                context);
      }
      if (t == null) {
        // The bounds include EQUAL bounds that ignore annotations.
        t =
            lubOfLowerBounds(
                var, var.getBounds().findProperLowerAndIgnoringEqualBounds(), true, context);
        if (!context.types.isSameType((Type) t.getJavaType(), (Type) instantiation.getJavaType())) {
          // The bound `var = t` would contradict the instantiation, so incorporating it would
          // derive false.
          continue;
        }
      }
      // `addBound` changes the instantiation only if it accepts the bound and returns true.  It
      // rejects `t` if `t` equals a stored bound (see ProperType#equals), which compares their
      // enclosing types only up to mutual subtyping and ignores the primary annotations of the
      // enclosing types.  That never discards a `t` whose primary annotations are not ignored:
      // ProperType#equals distinguishes such a `t` from every bound that ignores annotations, and
      // `var` has no proper EQUAL bound that does not ignore annotations, or
      // VariableBounds#setInstantiationFromEqualBound would have made that bound the instantiation.
      // A `t` that still ignores annotations, because the qualifier lower bounds do not cover every
      // hierarchy, can be discarded; then the instantiation keeps the primary annotations of the
      // enclosing types of a stored bound.
      if (var.getBounds().addBound(null, BoundKind.EQUAL, t)) {
        changed.add(var);
      }
    }
    if (!changed.isEmpty()) {
      boundSet.reachFixedPoint();
      checkNoFalse(boundSet, "after resolving ignored annotations of", vars);
    }
    return boundSet;
  }

  /**
   * Returns a map whose keys are the variables in {@code vars} whose instantiations ignore
   * annotations (see {@link AbstractType#ignoreAnnotations}), and that maps each key to the other
   * keys that it depends on. The map iterates over its keys in dependency order.
   *
   * <p>A key depends on another key if the origin (see {@link
   * AbstractType#getOriginInferenceVariables}) of one of its proper lower bounds, or of one of its
   * EQUAL bounds that ignore annotations, contains the other key, either directly or through the
   * origins of the instantiations of variables that are not keys (see {@link
   * #lowerBoundOriginVariables} and {@link #instantiationOriginVariables}). Each key comes after
   * the keys that it depends on. Keys that depend on each other cyclically come together, in the
   * order of {@code vars}, after the keys that the cycle depends on and before the keys that depend
   * on the cycle.
   *
   * @param vars variables
   * @return a map from each variable in {@code vars} whose instantiation ignores annotations, in
   *     dependency order, to the other such variables that it depends on
   */
  private static Map<Variable, Set<Variable>> ignoringInDependencyOrder(List<Variable> vars) {
    // The lub of a variable's lower bounds applies the current instantiations of the variables in
    // the bounds' origins, so a variable whose instantiation will be replaced must be resolved
    // first.  Otherwise, the result depends on the order of `vars`.
    Set<Variable> ignoring = new LinkedHashSet<>();
    for (Variable var : vars) {
      ProperType instantiation = var.getInstantiation();
      if (instantiation != null && instantiation.ignoreAnnotations) {
        ignoring.add(var);
      }
    }
    // Maps each variable in `ignoring` to the other variables in `ignoring` that it depends on.
    Map<Variable, Set<Variable>> dependsOn = new LinkedHashMap<>();
    for (Variable var : ignoring) {
      Set<Variable> dependencies = new LinkedHashSet<>();
      Queue<Variable> worklist = new ArrayDeque<>(lowerBoundOriginVariables(var));
      // Applying instantiations to a lower bound reads the instantiation of each variable in the
      // bound's origin.  The instantiation of a variable that is not in `ignoring` can have
      // annotations that come from the instantiation of a variable that is, through the origin of
      // the former instantiation, so follow the origins of instantiations.  The other bounds of a
      // variable that is not in `ignoring` do not affect its instantiation, so do not follow them.
      while (!worklist.isEmpty()) {
        Variable dependency = worklist.remove();
        if (dependencies.add(dependency) && !ignoring.contains(dependency)) {
          worklist.addAll(instantiationOriginVariables(dependency));
        }
      }
      dependencies.retainAll(ignoring);
      dependencies.remove(var);
      dependsOn.put(var, dependencies);
    }
    Map<Variable, Set<Variable>> result = new LinkedHashMap<>();
    for (Variable var : new DependencyOrderer(dependsOn).order()) {
      Set<Variable> dependencies = dependsOn.get(var);
      assert dependencies != null : "@AssumeAssertion(nullness): order() returns keys of dependsOn";
      result.put(var, dependencies);
    }
    return result;
  }

  /**
   * Orders the keys of a map from each variable to the variables that it depends on, so that each
   * key comes after the keys that it depends on. Keys that depend on each other cyclically come
   * together, in the order of the keys of the map, after the keys that the cycle depends on and
   * before the keys that depend on the cycle.
   *
   * <p>This class uses Tarjan's algorithm, which finds the strongly connected components of a graph
   * and emits each component after every component that it reaches, in time linear in the size of
   * the graph. This class then sorts the keys of each component into the order of the keys of the
   * map, which takes O(n log n) time in all for n keys. A strongly connected component is a maximal
   * set of keys in which each key depends, directly or indirectly, on every other one, such as a
   * cycle; a key that is in no cycle is a component by itself.
   */
  private static final class DependencyOrderer {

    /**
     * The map from each key to the keys that it depends on. Its iteration order is the order of the
     * keys.
     */
    private final Map<Variable, Set<Variable>> dependsOn;

    /** The keys of {@link #dependsOn}, in the iteration order of {@link #dependsOn}. */
    private final List<Variable> keys;

    /** Maps each key to its position in {@link #keys}. */
    private final Map<Variable, Integer> keyPosition = new HashMap<>();

    /**
     * For each key that the search has visited, the number of keys that the search visited before
     * it.
     */
    private final Map<Variable, Integer> visitIndex = new HashMap<>();

    /** The visited keys whose components the search has not emitted yet. */
    private final Deque<Variable> stack = new ArrayDeque<>();

    /** The keys in {@link #stack}. */
    private final Set<Variable> onStack = new HashSet<>();

    /** The keys that the search has emitted, in dependency order. */
    private final List<Variable> ordered = new ArrayList<>();

    /**
     * Creates a DependencyOrderer.
     *
     * @param dependsOn a map from each variable to the variables that it depends on, each of which
     *     is a key of the map
     */
    DependencyOrderer(Map<Variable, Set<Variable>> dependsOn) {
      this.dependsOn = dependsOn;
      this.keys = new ArrayList<>(dependsOn.keySet());
      for (int i = 0; i < keys.size(); i++) {
        keyPosition.put(keys.get(i), i);
      }
    }

    /**
     * Returns the keys of the map, in dependency order.
     *
     * @return the keys of the map, in dependency order
     */
    List<Variable> order() {
      for (Variable key : keys) {
        if (!visitIndex.containsKey(key)) {
          visit(key);
        }
      }
      return ordered;
    }

    /**
     * Visits {@code key} and every unvisited key that it depends on, directly or indirectly.
     * Appends to {@link #ordered} each strongly connected component whose root is one of them, once
     * the search has emitted every component that it depends on.
     *
     * @param key an unvisited key
     * @return the smallest {@link #visitIndex} of a key in {@link #stack} that the search reached
     *     from {@code key} (Tarjan's "low link")
     */
    private int visit(Variable key) {
      int index = visitIndex.size();
      visitIndex.put(key, index);
      int lowLink = index;
      stack.push(key);
      onStack.add(key);
      Set<Variable> dependencies = dependsOn.get(key);
      assert dependencies != null : "@AssumeAssertion(nullness): each dependency is a key";
      for (Variable dependency : dependencies) {
        Integer dependencyIndex = visitIndex.get(dependency);
        if (dependencyIndex == null) {
          lowLink = Math.min(lowLink, visit(dependency));
        } else if (onStack.contains(dependency)) {
          lowLink = Math.min(lowLink, dependencyIndex);
        }
      }
      if (lowLink == index) {
        // `key` is the root of a strongly connected component, whose members are `key` and the
        // keys above it in `stack`. Appending `keys.get(position)` rather than `member` puts in
        // `ordered` the key object itself, even if `member` is a different object that equals it.
        List<Integer> positions = new ArrayList<>();
        Variable member;
        do {
          member = stack.pop();
          onStack.remove(member);
          Integer position = keyPosition.get(member);
          assert position != null : "@AssumeAssertion(nullness): each dependency is a key";
          positions.add(position);
        } while (member != key);
        Collections.sort(positions);
        for (int position : positions) {
          ordered.add(keys.get(position));
        }
      }
      return lowLink;
    }
  }

  /**
   * Returns the supertype of {@code type} whose Java type is {@code javaType}, or null if this
   * method finds no such supertype that is a proper type. This method replaces a type variable,
   * including a captured one, with its upper bound until it reaches a type that is not a type
   * variable, and then calls {@link AbstractType#asSuper} on that type.
   *
   * @param type a proper type
   * @param javaType a supertype of the Java type of {@code type}
   * @param context the context
   * @return the supertype of {@code type} whose Java type is {@code javaType}, or null
   */
  private static @Nullable ProperType asSupertype(
      ProperType type, TypeMirror javaType, Java8InferenceContext context) {
    AbstractType current = type;
    while (current != null && current.isProper()) {
      if (context.types.isSameType((Type) current.getJavaType(), (Type) javaType)) {
        return (ProperType) current;
      }
      if (current.getTypeKind() == TypeKind.TYPEVAR) {
        current = current.getTypeVarUpperBound();
      } else {
        AbstractType asSuper = current.asSuper(javaType);
        return asSuper != null
                && asSuper.isProper()
                && context.types.isSameType((Type) asSuper.getJavaType(), (Type) javaType)
            ? (ProperType) asSuper
            : null;
      }
    }
    return null;
  }

  /**
   * Throws {@link BugInCF} if {@code boundSet} contains the false bound.
   *
   * @param boundSet a bound set that should not contain the false bound
   * @param where the location where the check is performed, for the error message
   * @param vars the variables being resolved, for the error message
   */
  private static void checkNoFalse(BoundSet boundSet, String where, Collection<Variable> vars) {
    if (boundSet.containsFalse()) {
      throw new BugInCF("Bound set contains false %s %s.", where, vars);
    }
  }

  /** The context. */
  private final Java8InferenceContext context;

  /** The set of dependencies between the variables. */
  private final Dependencies dependencies;

  /**
   * If true, resolution skips directly to the step that introduces fresh type variables, rather
   * than instantiating a variable from its proper lower or upper bounds.
   */
  private final boolean freshTypeVariablesOnly;

  /**
   * Creates a resolution.
   *
   * @param context the context
   * @param dependencies the dependencies
   * @param freshTypeVariablesOnly if true, skip directly to the resolution step that introduces
   *     fresh type variables; if false, first try to instantiate each variable from its proper
   *     lower or upper bounds
   */
  private Resolution(
      Java8InferenceContext context, Dependencies dependencies, boolean freshTypeVariablesOnly) {
    this.context = context;
    this.dependencies = dependencies;
    this.freshTypeVariablesOnly = freshTypeVariablesOnly;
  }

  /**
   * Resolves all the variables in {@code unresolvedVars}.
   *
   * @param boundSet current bound set
   * @param unresolvedVars a set of unresolved variables that includes all dependencies
   * @return the bound set with the resolved bounds
   */
  private BoundSet resolve(BoundSet boundSet, Queue<Variable> unresolvedVars) {
    List<Variable> resolvedVars = boundSet.getInstantiatedVariables();

    while (!unresolvedVars.isEmpty()) {
      checkNoFalse(boundSet, "while resolving", unresolvedVars);

      Set<Variable> smallestDependencySet = getSmallestDependencySet(resolvedVars, unresolvedVars);

      // Resolve the smallest unresolved dependency set.
      boundSet = resolveSmallestSet(smallestDependencySet, boundSet);

      resolvedVars = boundSet.getInstantiatedVariables();
      unresolvedVars.removeAll(resolvedVars);
    }
    return boundSet;
  }

  /**
   * Returns the smallest set of unresolved variables that includes any variable on which a variable
   * in the set depends.
   *
   * @param resolvedVars variables that have been resolved
   * @param unresolvedVars variables that have not been resolved; must be non-empty
   * @return the smallest set of unresolved variables
   */
  private Set<Variable> getSmallestDependencySet(
      List<Variable> resolvedVars, Queue<Variable> unresolvedVars) {
    Set<Variable> smallestDependencySet = null;
    // This loop is looking for the smallest set of dependencies that have not been resolved.
    for (Variable alpha : unresolvedVars) {
      Set<Variable> alphasDependencySet = dependencies.get(alpha);
      alphasDependencySet.removeAll(resolvedVars);

      if (smallestDependencySet == null
          || alphasDependencySet.size() < smallestDependencySet.size()) {
        smallestDependencySet = alphasDependencySet;
      }

      if (smallestDependencySet.size() == 1) {
        // If the size is 1, then alpha has the smallest possible set of unresolved
        // dependencies.
        // (A variable is always dependent on itself.) So, stop looking for smaller ones.
        break;
      }
    }
    if (smallestDependencySet == null) {
      throw new BugInCF("getSmallestDependencySet: no unresolved variables");
    }
    return smallestDependencySet;
  }

  /**
   * Resolves {@code as}.
   *
   * <p>If {@link #freshTypeVariablesOnly} is true, this method uses only the resolution algorithm
   * for captured variables, which introduces fresh type variables.
   *
   * @param as the smallest set of unresolved variables that includes any variable on which a
   *     variable in the set depends
   * @param boundSet current bound set
   * @return current bound set
   */
  private BoundSet resolveSmallestSet(Set<Variable> as, BoundSet boundSet) {
    checkNoFalse(boundSet, "on entry to resolveSmallestSet for", as);

    if (freshTypeVariablesOnly) {
      // TODO: Two variables in `as` with an equal bound to each other, such as a record pattern's
      // alpha and the beta for a captured wildcard, each get their own fresh type variable, and
      // each variable ends up with the other variable's fresh type variable as an additional
      // equal bound.  The upward projection of the record pattern's type removes both fresh type
      // variables, so the extra equal bounds have no known effect.  Creating one fresh type
      // variable per set of equal variables would avoid the extra equal bounds.
      return resolveWithCapture(as, boundSet, context);
    }

    if (boundSet.containsCapture(as)) {
      // Wait to resolve variables that have an equal bound to a capture variable that has not been
      // resloved.
      Set<Variable> deferred = new LinkedHashSet<>();
      for (Variable v : as) {
        if (!v.isCaptureVariable() && hasUnresolvedEqualBoundToCaptureWithin(v, as)) {
          deferred.add(v);
        }
      }
      Set<Variable> toResolveNow = new LinkedHashSet<>(as);
      toResolveNow.removeAll(deferred);

      BoundSet resolvedBounds = resolveWithoutCapture(toResolveNow, boundSet);
      toResolveNow.removeAll(boundSet.getInstantiatedVariables());
      // Then resolve the capture variables (and any non-captures that depend on them directly).
      deferred.addAll(toResolveNow);
      return resolveWithCapture(deferred, resolvedBounds, context);
    } else {
      BoundSet copy = new BoundSet(boundSet);
      // Save the current bounds in case the first attempt at resolution fails.
      copy.saveBounds();
      Set<ExpressionTree> savedNeedUncheckedConversion =
          new LinkedHashSet<>(context.needUncheckedConversion);
      try {
        BoundSet resolvedBounds = resolveWithoutCapture(as, boundSet);
        if (!resolvedBounds.containsFalse()) {
          return resolvedBounds;
        }
      } catch (FalseBoundException ex) {
        // Try with capture.
      }
      boundSet = copy;
      // If resolveWithoutCapture fails, then undo all resolved variables from the failed attempt,
      // and forget any unchecked conversion that only the failed attempt needed.
      boundSet.restore();
      context.needUncheckedConversion.retainAll(savedNeedUncheckedConversion);
      return resolveWithCapture(as, boundSet, context);
    }
  }

  /**
   * Returns true if {@code v} has an {@code EQUAL} bound that contains a capture variable in {@code
   * as} that does not yet have an instantiation.
   *
   * @param v a variable
   * @param as a set of variables being resolved together
   * @return true if {@code v} has an unresolved {@code EQUAL} bound to a capture variable in {@code
   *     as}
   */
  private static boolean hasUnresolvedEqualBoundToCaptureWithin(Variable v, Set<Variable> as) {
    for (AbstractType t : v.getBounds().getBoundsOfKind(VariableBounds.BoundKind.EQUAL)) {
      for (Variable contained : t.getInferenceVariables()) {
        if (contained.isCaptureVariable()
            && as.contains(contained)
            && !contained.getBounds().hasInstantiation()) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Applies the instantiated variables to the bounds of the variables in {@code variables}. This
   * might result in an instantiation being found of a variable in {@code variables}. All
   * instantiated variables are removed from {@code variables}.
   *
   * @param variables a list of variables; side-effected by this method
   */
  private static void applyAndRemoveInstantiations(List<Variable> variables) {
    boolean changed;
    do {
      changed = false;
      for (Variable v : variables) {
        if (v.getBounds().hasInstantiation()) {
          continue;
        }
        v.getBounds().applyInstantiationsToBounds();
        if (v.getBounds().hasInstantiation()) {
          // If v now has an instantiation, then loop through all the variables again to apply it to
          // all the bounds of the other variables.
          changed = true;
        }
      }
    } while (changed);
    variables.removeIf(v -> v.getBounds().hasInstantiation());
  }

  /**
   * Resolves all variables in {@code as} by instantiating each to the greatest lower bound of its
   * proper upper bounds. This might fail, in which case resolveWithCapture will need to be used
   * instead.
   *
   * <p>Resolves all non-captured variables in {@code as} by:
   *
   * <ul>
   *   <li>Resolving all variables with proper lower bounds by instantiating them to the least upper
   *       bound of their proper lower bounds. The instantiations are applied to the bounds of all
   *       variables in {@code as}. Then this step is repeated until no new instantiations are
   *       found.
   *   <li>Resolving all remaining variables using the greatest lower bound of their proper upper
   *       bounds.
   * </ul>
   *
   * Then all bounds are reduced and incorporated into {@code boundSet}.
   *
   * <p>Any of these steps might fail, in which case the resulting bound set will contain false and
   * {@link #resolveWithCapture(Set, BoundSet, Java8InferenceContext)} should be used instead.
   *
   * @param as variables to resolve
   * @param boundSet the bound set to use
   * @return the resolved bound set
   */
  private BoundSet resolveWithoutCapture(Set<Variable> as, BoundSet boundSet) {
    BoundSet resolvedBoundSet = new BoundSet(context);
    List<Variable> varsToResolve = new ArrayList<>(as);
    varsToResolve.removeIf(Variable::isCaptureVariable);
    applyAndRemoveInstantiations(varsToResolve);

    // Resolve variables with proper lower bounds first.
    boolean changed = true;
    while (changed) {
      changed = false;
      for (Variable variable : varsToResolve) {
        Set<ProperType> lowerBounds = variable.getBounds().findProperLowerBounds();
        if (!lowerBounds.isEmpty()) {
          resolveWithLowerBounds(variable, lowerBounds, context);
          changed = true;
        }
      }
      applyAndRemoveInstantiations(varsToResolve);
    }

    // Resolve with upper bounds.
    for (Variable variable : varsToResolve) {
      Set<ProperType> upperBounds = variable.getBounds().findProperUpperBounds();
      if (!upperBounds.isEmpty()) {
        // Object is always an upper bound so this branch is always executed.
        resolveWithUpperBounds(variable, upperBounds);
      }
    }
    applyAndRemoveInstantiations(varsToResolve);

    if (!varsToResolve.isEmpty()) {
      resolvedBoundSet.addFalse();
    }
    boundSet.incorporateToFixedPoint(resolvedBoundSet);
    return boundSet;
  }

  /**
   * Resolves {@code variable} by instantiating it to the greatest lower bound of its proper upper
   * bounds.
   *
   * @param variable a variable to resolve
   * @param upperBounds {@code variable}'s nonempty set of proper upper bounds
   */
  private void resolveWithUpperBounds(Variable variable, Set<ProperType> upperBounds) {
    // Per JLS 18.4, use RuntimeException only if the bound set contains "throws `variable`" and
    // *each* proper upper bound of `variable` is a supertype of RuntimeException.
    boolean useRuntimeException = variable.getBounds().hasThrowsBound();
    for (ProperType liProperType : upperBounds) {
      TypeMirror li = liProperType.getJavaType();
      if (useRuntimeException) {
        useRuntimeException = context.env.getTypeUtils().isSubtype(context.runtimeException, li);
      }
    }
    // Pass all the bounds to `glb` at once, rather than combining them two at a time here, because
    // `glb` replaces ignored annotations using all of its inputs.  The greatest lower bound of
    // proper types is a proper type.
    ProperType ti =
        useRuntimeException
            ? context.inferenceTypeFactory.getRuntimeException()
            : (ProperType) context.inferenceTypeFactory.glb(upperBounds);
    assert ti != null : "@AssumeAssertion(nullness): upperBounds is nonempty";
    variable.getBounds().addBound(null, BoundKind.EQUAL, ti);
  }

  /**
   * Resolves {@code variable} by instantiating it to the least upper bound of its proper lower
   * bounds.
   *
   * @param variable a variable to resolve
   * @param lowerBounds {@code variable}'s nonempty set of proper lower bounds
   * @param context the context
   */
  private static void resolveWithLowerBounds(
      Variable variable, Set<ProperType> lowerBounds, Java8InferenceContext context) {
    variable
        .getBounds()
        .addBound(null, BoundKind.EQUAL, lubOfLowerBounds(variable, lowerBounds, false, context));
  }

  /**
   * Returns the least upper bound of {@code lowerBounds}, with the qualifier lower bounds of {@code
   * variable} applied.
   *
   * <p>The qualifier lower bounds of {@code variable} are lubbed into the primary annotations of
   * the least upper bound of {@code lowerBounds}, or replace them if {@code
   * replaceIgnoredAnnotations} is true and that type ignores annotations and is not a type
   * variable. In the latter case, the result ignores annotations only if the qualifier lower bounds
   * do not cover every hierarchy (see {@link ProperType#withPrimaryAnnotationsReplaced}). If that
   * type is a type variable, then the result is the least upper bound of that type variable and the
   * same type variable with the qualifier lower bounds as primary annotations (see {@link
   * #lubWithQualifiers}).
   *
   * <p>The result might share its AnnotatedTypeMirror with an element of {@code lowerBounds}, which
   * is stored in a hash set of bounds. Callers must not mutate the result.
   *
   * @param variable a variable
   * @param lowerBounds a nonempty set of proper types, each of which is a lower bound of {@code
   *     variable} or has the Java type of {@code variable}
   * @param replaceIgnoredAnnotations if true, and the least upper bound ignores annotations (see
   *     {@link AbstractType#ignoreAnnotations}) and is not a type variable, then its primary
   *     annotations are replaced by the least upper bound of the qualifier lower bounds of {@code
   *     variable}, rather than lubbed with them
   * @param context the context
   * @return the least upper bound of {@code lowerBounds}, with the qualifier lower bounds of {@code
   *     variable} applied
   */
  private static ProperType lubOfLowerBounds(
      Variable variable,
      Set<ProperType> lowerBounds,
      boolean replaceIgnoredAnnotations,
      Java8InferenceContext context) {
    ProperType lubProperType = context.inferenceTypeFactory.lub(lowerBounds);
    assert lubProperType != null : "@AssumeAssertion(nullness): lowerBounds is nonempty";
    Set<AbstractQualifier> qualifierLowerBounds =
        variable.getBounds().getQualifierBoundsOfKind(BoundKind.LOWER);
    if (!qualifierLowerBounds.isEmpty()) {
      QualifierHierarchy qh = context.typeFactory.getQualifierHierarchy();
      AnnotationMirrorSet lubAnnos = AbstractQualifier.lub(qualifierLowerBounds, context);
      if (lubProperType.getAnnotatedType().getKind() != TypeKind.TYPEVAR
          && replaceIgnoredAnnotations
          && lubProperType.ignoreAnnotations) {
        // The primary annotations of `lubProperType` say nothing about `variable`'s, so the
        // qualifier lower bounds replace them rather than being lubbed with them.  Replacing them
        // when only some hierarchies are ignored would discard the others, such as the H1
        // annotation of a lower bound from a use whose primary annotation is in H2 only.  For a
        // type variable, `lubWithQualifiers` lubs the qualifier lower bounds with the type
        // variable instead, because a type variable that has no primary annotation in a hierarchy
        // stands for every type within its bounds, and replacing would yield a type that is not a
        // supertype of the type variable, such as `@NonNull U` for `U extends @Nullable Object`.
        //
        // The replacement annotations are derived from `variable`'s bounds, so they are not
        // ignored: if they cover every hierarchy, then the result does not ignore annotations, and
        // its annotations are checked against `variable`'s other bounds.  In hierarchies that they
        // do not cover, the ignored annotations remain.
        //
        // TODO: A type that ignores annotations can still have an explicit primary annotation in
        // some hierarchy: UseOfVariable#applyInstantiations copies a use's explicit annotation in
        // one hierarchy into an instantiation that ignores annotations, and the result ignores
        // annotations in every hierarchy.  If such a type is an EQUAL bound of `variable` (see
        // VariableBounds#findProperLowerAndIgnoringEqualBounds), then a qualifier lower bound in
        // the hierarchy of that explicit annotation replaces it here rather than being lubbed with
        // it.  Fixing this requires AbstractType#ignoreAnnotations to record the hierarchies in
        // which primary annotations are ignored (see the TODO in
        // ProperType#withPrimaryAnnotationsReplaced), so that annotations are replaced only in
        // those hierarchies and lubbed in the others.
        return lubProperType.withPrimaryAnnotationsReplaced(lubAnnos, false);
      }
      // `lub` may return a type that shares its AnnotatedTypeMirror with one of `lowerBounds`,
      // which is still stored in a hash set of bounds.  Replacing annotations in place would
      // change that bound's hash code while it is in the set, so copy before mutating.  Only the
      // primary annotations are changed below, so the copy keeps the origin.
      // ProperType#applyInstantiations keeps that change when it rebuilds the type from its origin
      // (see IgnoredAnnotations#copyPrimaryAnnotations).
      lubProperType = lubProperType.copy();
      if (lubProperType.getAnnotatedType().getKind() != TypeKind.TYPEVAR) {
        // A proper lower bound's primary annotations say nothing about `variable`'s only in the
        // hierarchies of the use's explicit primary annotation, where UseOfVariable#addBound made
        // them bottom, so lubbing them is already correct.
        Set<? extends AnnotationMirror> newLubAnnos =
            qh.leastUpperBoundsQualifiersOnly(
                lubAnnos, lubProperType.getAnnotatedType().getPrimaryAnnotations());
        lubProperType.getAnnotatedType().replaceAnnotations(newLubAnnos);
      } else {
        // If `lubProperType` ignores annotations, then the result keeps ignoring them even if
        // `lubAnnos` covers every hierarchy.  If it did not, inference would check it against the
        // target type, and for `U local = pickNN(nn, null)`, where the lower bound of the
        // inference variable comes from `@NonNull T a` and so ignores annotations, would reject
        // `@Nullable U` even though `local` can hold null; see InferenceFactory#assignedToVariable.
        // If `lubProperType` does not ignore annotations, as for `U local = pick(u, null)`, then
        // inference does check `@Nullable U` against the target type and rejects it.  Inference is
        // then tried again with the local-variable default applied to the target type; see
        // InferenceFactory#localVariableDefaultChangesTargetType.
        //
        // The lower bound might not have a primary annotation in every hierarchy, because it can
        // itself be a type variable, as for the capture of `? super U`.  So `lubWithQualifiers`
        // uses the effective annotations of the lower bound.
        lubWithQualifiers((AnnotatedTypeVariable) lubProperType.getAnnotatedType(), lubAnnos, qh);
      }
    }
    return lubProperType;
  }

  /**
   * Changes {@code typeVar} to the least upper bound of {@code typeVar} and the same type variable
   * with {@code annos} as its primary annotations. In each hierarchy of {@code annos}:
   *
   * <ul>
   *   <li>If {@code typeVar} has a primary annotation, then this method replaces it by the least
   *       upper bound of it and the annotation in {@code annos}.
   *   <li>Otherwise, if the annotation in {@code annos} is a subtype of the effective annotation of
   *       the lower bound of {@code typeVar}, then this method changes nothing, because every type
   *       that {@code typeVar} stands for already has an annotation that is a supertype of that
   *       annotation.
   *   <li>Otherwise, this method adds, as a primary annotation, the least upper bound of the
   *       annotation in {@code annos} and the effective annotation of the upper bound of {@code
   *       typeVar}.
   * </ul>
   *
   * <p>A use of a type variable without a primary annotation stands for every type within the type
   * variable's bounds, and the type hierarchy compares two such uses of the same type variable for
   * equality. Changing only the annotation of the lower bound of {@code typeVar} would therefore
   * yield a type that is not a supertype of {@code typeVar}, and whose upper bound can be lower
   * than its lower bound, as in {@code U extends @NonNull Object super @Nullable Void}. Adding a
   * primary annotation changes both bounds.
   *
   * @param typeVar a use of a type variable, which this method side-effects
   * @param annos qualifiers, at most one per hierarchy, such as the least upper bound of the
   *     qualifier lower bounds of a variable
   * @param qh the qualifier hierarchy
   */
  private static void lubWithQualifiers(
      AnnotatedTypeVariable typeVar, Set<? extends AnnotationMirror> annos, QualifierHierarchy qh) {
    for (AnnotationMirror anno : annos) {
      AnnotationMirror top = qh.getTopAnnotation(anno);
      AnnotationMirror primary = typeVar.getPrimaryAnnotationInHierarchy(top);
      AnnotationMirror other;
      if (primary != null) {
        other = primary;
      } else {
        AnnotationMirror lowerBoundAnno =
            qh.findAnnotationInHierarchy(
                AnnotatedTypes.findEffectiveLowerBoundAnnotations(qh, typeVar), top);
        if (lowerBoundAnno != null && qh.isSubtypeQualifiersOnly(anno, lowerBoundAnno)) {
          continue;
        }
        other = typeVar.getAnnotationInHierarchy(top);
      }
      AnnotationMirror lub = other == null ? anno : qh.leastUpperBoundQualifiersOnly(anno, other);
      assert lub != null : "@AssumeAssertion(nullness): anno and other are in the same hierarchy";
      typeVar.replaceAnnotation(lub);
    }
  }

  /**
   * Instantiates the variables in {@code as} by creating fresh type variables using the bounds of
   * the variables.
   *
   * @param as a set of variables to resolve
   * @param boundSet the bound set to use
   * @param context the context
   * @return the resolved bound set
   */
  private static BoundSet resolveWithCapture(
      Set<Variable> as, BoundSet boundSet, Java8InferenceContext context) {
    checkNoFalse(boundSet, "on entry to resolveWithCapture for", as);
    boundSet.removeCaptures(as);
    List<Variable> asList = new ArrayList<>();
    List<AbstractType> typeArg = new ArrayList<>();
    // The variables that the upper bounds of the fresh type variables contain.
    Set<Variable> upperBoundVars = new LinkedHashSet<>();

    for (Variable variable : as) {
      variable.getBounds().applyInstantiationsToBounds();
      if (variable.getBounds().hasInstantiation()) {
        // If `variable` is equal to a variable that was resolved previously, then `variable` now
        // has an instantiation.
        continue;
      }
      asList.add(variable);
      Set<ProperType> lowerBounds = variable.getBounds().findProperLowerBounds();
      if (variable instanceof CaptureVariable captureVariable) {
        // See CaptureVariable#getWildcardLowerBound.
        AbstractType wildcardLowerBound = captureVariable.getWildcardLowerBound();
        if (wildcardLowerBound != null) {
          wildcardLowerBound = wildcardLowerBound.applyInstantiations();
          // `variable` depends on every variable in the capture bound, including those in
          // `wildcardLowerBound` (see BoundSet#getDependencies), so any variable still in it is
          // being resolved in this same set.  Like any other lower bound that is not proper, it
          // is not used (JLS 18.4).
          if (wildcardLowerBound.isProper()) {
            lowerBounds.add((ProperType) wildcardLowerBound);
          }
        }
      }
      ProperType lowerBound = context.inferenceTypeFactory.lub(lowerBounds);
      if (lowerBound != null) {
        // The annotated type is mutated below and by `createFreshTypeVariable`, but `lub` may
        // return a type that shares its AnnotatedTypeMirror with one of `lowerBounds`, which is
        // still stored in a hash set of bounds.  Replacing annotations in place would change that
        // bound's hash code while it is in the set, so copy before mutating.
        lowerBound =
            (ProperType)
                lowerBound.create(
                    lowerBound.getAnnotatedType().deepCopy(), lowerBound.ignoreAnnotations);
      }

      Set<? extends AnnotationMirror> lowerBoundAnnos;
      Set<AbstractQualifier> qualifierLowerBounds =
          variable.getBounds().getQualifierBoundsOfKind(BoundKind.LOWER);
      if (!qualifierLowerBounds.isEmpty()) {
        QualifierHierarchy qh = context.typeFactory.getQualifierHierarchy();
        lowerBoundAnnos = AbstractQualifier.lub(qualifierLowerBounds, context);
        if (lowerBound != null) {
          if (lowerBound.getAnnotatedType().getKind() != TypeKind.TYPEVAR) {
            lubIntoPrimaryAnnotations(lowerBound.getAnnotatedType(), lowerBoundAnnos, qh);
          } else {
            AnnotatedTypeVariable lubTV = (AnnotatedTypeVariable) lowerBound.getAnnotatedType();
            lubIntoPrimaryAnnotations(lubTV.getLowerBound(), lowerBoundAnnos, qh);
          }
        }
      } else {
        lowerBoundAnnos = Collections.emptySet();
      }

      Set<AbstractType> upperBounds = variable.getBounds().upperBounds();
      // Omit bounds that contain uninstantiated variables outside `as`, such as `alpha` in
      // `variable <: alpha`.  An instantiated variable is not a reason to omit a bound:
      // getSubsTypeArgs below applies the instantiation, and omitting the bound would lose a real
      // constraint on the fresh type variable.  There are two reasons that the instantiation might
      // not have been applied to the bound already:
      //  * The instantiation has ignored annotations, either its primary annotations or those at
      //    nested positions (see InferenceType#applyInstantiations), and the result of applying it
      //    would not be proper.  The instantiated variable can be in `as` or not.
      //  * The instantiated variable is in `as`, and it gets its instantiation in a later iteration
      //    of this loop, after this iteration examines the bound.
      //
      // TODO: If the instantiation has ignored annotations, then the bound of the fresh type
      // variable treats the annotations at the ignored positions of that instantiation as real, and
      // those annotations do not change if the instantiation changes later.  See the TODO in
      // InferenceFactory#getSubsTypeArgs for possible fixes.
      upperBounds.removeIf(u ->
          !u.getInferenceVariables().stream()
              .allMatch(v -> as.contains(v) || v.getInstantiation() != null));
      for (AbstractType u : upperBounds) {
        upperBoundVars.addAll(u.getInferenceVariables());
      }
      AbstractType upperBound = context.inferenceTypeFactory.glb(upperBounds);
      if (upperBound != null) {
        // `glb` returns its argument when `upperBounds` is a singleton, and that type is still
        // stored in `variable`'s set of upper bounds.  See the comment about `lowerBound` above.
        upperBound =
            upperBound.create(
                upperBound.getAnnotatedType().deepCopy(), upperBound.ignoreAnnotations);
      }
      Set<? extends AnnotationMirror> upperBoundAnnos;
      Set<AbstractQualifier> qualifierUpperBounds =
          variable.getBounds().getQualifierBoundsOfKind(BoundKind.UPPER);
      if (!qualifierUpperBounds.isEmpty()) {
        upperBoundAnnos = AbstractQualifier.glb(qualifierUpperBounds, context);
        if (upperBound != null) {
          glbIntoPrimaryAnnotations(
              upperBound.getAnnotatedType(),
              upperBoundAnnos,
              context.typeFactory.getQualifierHierarchy());
        }
      } else {
        upperBoundAnnos = Collections.emptySet();
      }

      AbstractType freshTypeVar =
          context.inferenceTypeFactory.createFreshTypeVariable(
              lowerBound, lowerBoundAnnos, upperBound, upperBoundAnnos);
      typeArg.add(freshTypeVar);
    }

    // Every variable in an upper bound that is not replaced by a fresh type variable has an
    // instantiation: either it is outside `as` (see the `removeIf` above), or it is in `as` but
    // had an instantiation when the loop above reached it, so the loop skipped it.  Such a variable
    // can be reached after the bound that contains it was examined, so this set is computed after
    // the loop.
    Set<Variable> instantiated = new LinkedHashSet<>(upperBoundVars);
    asList.forEach(instantiated::remove);
    List<AbstractType> subsTypeArg =
        context.inferenceTypeFactory.getSubsTypeArgs(typeArg, asList, instantiated);

    // Create the new bounds.
    for (int i = 0; i < asList.size(); i++) {
      Variable variable = asList.get(i);
      variable.getBounds().addBound(null, VariableBounds.BoundKind.EQUAL, subsTypeArg.get(i));
    }

    boundSet.reachFixedPoint();
    return boundSet;
  }

  /**
   * In each hierarchy of {@code annos}, replaces the primary annotation of {@code type} by the
   * least upper bound of the effective annotation of {@code type} and the annotation in {@code
   * annos}. If {@code type} is a type variable that has no primary annotation in the hierarchy, and
   * the annotation in {@code annos} is a subtype of the effective annotation of the type variable's
   * lower bound, then this method changes nothing in that hierarchy, because {@code type} is
   * already a supertype of the same type with the annotation in {@code annos}.
   *
   * @param type a type; side-effected by this method
   * @param annos qualifiers, at most one per hierarchy; a hierarchy can have none, because the
   *     qualifier bounds of a variable do not necessarily cover every hierarchy
   * @param qh the qualifier hierarchy
   */
  private static void lubIntoPrimaryAnnotations(
      AnnotatedTypeMirror type, Set<? extends AnnotationMirror> annos, QualifierHierarchy qh) {
    for (AnnotationMirror anno : annos) {
      if (type.getKind() == TypeKind.TYPEVAR
          && type.getPrimaryAnnotationInHierarchy(anno) == null) {
        AnnotationMirror lowerBoundAnno =
            qh.findAnnotationInSameHierarchy(
                AnnotatedTypes.findEffectiveLowerBoundAnnotations(qh, type), anno);
        if (lowerBoundAnno != null && qh.isSubtypeQualifiersOnly(anno, lowerBoundAnno)) {
          continue;
        }
      }
      AnnotationMirror effective = type.getAnnotationInHierarchy(anno);
      AnnotationMirror lub =
          effective == null ? anno : qh.leastUpperBoundQualifiersOnly(anno, effective);
      assert lub != null
          : "@AssumeAssertion(nullness): anno and effective are in the same hierarchy";
      type.replaceAnnotation(lub);
    }
  }

  /**
   * In each hierarchy of {@code annos}, replaces the primary annotation of {@code type} by the
   * greatest lower bound of the effective annotation of {@code type} and the annotation in {@code
   * annos}. If the effective annotation is already a subtype of the annotation in {@code annos},
   * then this method changes nothing in that hierarchy. In particular, it does not add a primary
   * annotation to a type variable, which would give a type that is not a subtype of the type
   * variable, such as {@code @Nullable U} for {@code U extends @Nullable Object}.
   *
   * <p>If {@code type} is a type variable that has no primary annotation in the hierarchy, and the
   * effective annotation of its upper bound is not a subtype of the annotation in {@code annos},
   * then this method uses the effective annotation of the type variable's lower bound in place of
   * the effective annotation of {@code type}. A primary annotation {@code @Q} on a type variable
   * {@code U} gives a subtype of {@code U} only if {@code @Q} is a subtype of the effective
   * annotation of the lower bound of {@code U}, because {@code U} can be instantiated at its lower
   * bound.
   *
   * @param type a type; side-effected by this method
   * @param annos qualifiers, at most one per hierarchy; a hierarchy can have none, because the
   *     qualifier bounds of a variable do not necessarily cover every hierarchy
   * @param qh the qualifier hierarchy
   */
  private static void glbIntoPrimaryAnnotations(
      AnnotatedTypeMirror type, Set<? extends AnnotationMirror> annos, QualifierHierarchy qh) {
    for (AnnotationMirror anno : annos) {
      AnnotationMirror effective = type.getAnnotationInHierarchy(anno);
      if (effective != null && qh.isSubtypeQualifiersOnly(effective, anno)) {
        continue;
      }
      if (type.getKind() == TypeKind.TYPEVAR
          && type.getPrimaryAnnotationInHierarchy(anno) == null) {
        effective =
            qh.findAnnotationInSameHierarchy(
                AnnotatedTypes.findEffectiveLowerBoundAnnotations(qh, type), anno);
      }
      AnnotationMirror glb =
          effective == null ? anno : qh.greatestLowerBoundQualifiersOnly(anno, effective);
      assert glb != null
          : "@AssumeAssertion(nullness): anno and effective are in the same hierarchy";
      type.replaceAnnotation(glb);
    }
  }
}
