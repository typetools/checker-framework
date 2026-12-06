package org.checkerframework.framework.util.typeinference8.util;

import com.sun.source.tree.ExpressionTree;
import com.sun.tools.javac.code.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.QualifierHierarchy;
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
 * <p>The entry points are two static methods, {@link #resolve(Collection, BoundSet,
 * Java8InferenceContext)} and {@link #resolve(Variable, BoundSet, Java8InferenceContext)}, which
 * create {@link Resolution} objects that actually perform the resolution.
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
    // So resolveIgnoredAnnotations is applied to all of them.

    // Remove any variables that already have instantiations
    unresolvedVars.removeAll(resolvedVars);
    if (unresolvedVars.isEmpty()) {
      return resolveIgnoredAnnotations(
          withOriginDependencies(originalAs, dependencies), boundSet, context);
    }

    // Resolve the variables
    Resolution resolution = new Resolution(context, dependencies);
    boundSet = resolution.resolve(boundSet, unresolvedVars);
    checkNoFalse(boundSet, "after resolving", as);
    // The origin dependencies are computed after resolution, which can give a variable an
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
    Resolution resolution = new Resolution(context, dependencies);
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
   * #resolveIgnoredAnnotations}. That includes the variables in {@code dependencies}, and also the
   * variables that the origins of their bounds and instantiations contain (see {@link
   * VariableBounds#getVariablesContainedInBoundOrigins}), transitively. A bound that is a proper
   * type has no inference variables, so {@code dependencies} omits the variables of its origin; but
   * their instantiations determine the annotations at its ignored positions, so they must be
   * repaired too. The origin dependencies are not added to {@code dependencies}, which resolution
   * of the Java types uses.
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
      for (Variable originVar : var.getBounds().getVariablesContainedInBoundOrigins()) {
        for (Variable dependency : dependencies.get(originVar)) {
          if (result.add(dependency)) {
            worklist.add(dependency);
          }
        }
      }
    }
    return new ArrayList<>(result);
  }

  /**
   * For each variable in {@code vars} whose instantiation's primary annotations are ignored (see
   * {@link AbstractType#ignoreAnnotations}), adds the bound {@code var = t}, where {@code t} is the
   * supertype, whose Java type is the instantiation's, of the {@link #lubOfLowerBounds} of the
   * variable's proper lower bounds (see {@link #asSupertype}). If the variable has no proper lower
   * bound, or there is no such supertype, then {@code t} is {@link #lubOfLowerBounds} of {@link
   * org.checkerframework.framework.util.typeinference8.types.VariableBounds#findProperLowerAndIgnoringEqualBounds},
   * and no bound is added if the Java type of {@code t} is not that of the instantiation. The new
   * bounds are incorporated before the next variable's {@code t} is computed, so that {@code t}
   * reflects the new instantiations of the variables before it, and again at the end.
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
    // True if a bound has been added since the bound set was last incorporated.
    boolean added = false;
    for (Variable var : ignoringInDependencyOrder(vars)) {
      if (added) {
        // The new instantiation of a variable earlier in the order reaches the lower bounds of
        // `var` only through incorporation.  A lower bound's origin can contain a variable, not in
        // the order, whose instantiation has an origin that contains the earlier one.  Applying
        // instantiations to that lower bound uses the stored instantiation of the variable in its
        // origin (see the TODO in ProperType#applyInstantiations), and that instantiation is
        // refreshed only by incorporation.  So incorporate before reading the lower bounds of
        // `var`; otherwise, its new instantiation might keep an annotation from an old one, and a
        // new instantiation that has no origin would never be refreshed.
        boundSet.reachFixedPoint();
        checkNoFalse(boundSet, "while resolving ignored annotations of", vars);
        added = false;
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
      // rejects `t` if `t` equals a stored bound (see ProperType#equals), even if the two differ in
      // the annotations of their enclosing types.  That never discards a `t` whose primary
      // annotations are not ignored: ProperType#equals distinguishes such a `t` from every bound
      // that ignores annotations, and `var` has no proper EQUAL bound that does not ignore
      // annotations, or VariableBounds#setInstantiationFromEqualBound would have made that bound
      // the instantiation.  A `t` that still ignores annotations, because the qualifier lower
      // bounds do not cover every hierarchy, can be discarded; then the instantiation keeps the
      // annotations of the enclosing types of a stored bound.
      added |= var.getBounds().addBound(null, BoundKind.EQUAL, t);
    }
    if (added) {
      boundSet.reachFixedPoint();
      checkNoFalse(boundSet, "after resolving ignored annotations of", vars);
    }
    return boundSet;
  }

  /**
   * Returns the variables in {@code vars} whose instantiations ignore annotations (see {@link
   * AbstractType#ignoreAnnotations}), ordered so that each comes after the others of them that the
   * origin of one of its proper lower bounds contains (see {@link
   * AbstractType#getOriginInferenceVariables}), directly or through other variables (see {@link
   * org.checkerframework.framework.util.typeinference8.types.VariableBounds#getVariablesContainedInBoundOrigins}).
   * Variables that depend on each other cyclically come together, in the order of {@code vars},
   * after the variables that the cycle depends on and before the variables that depend on the
   * cycle.
   *
   * @param vars variables
   * @return the variables in {@code vars} whose instantiations ignore annotations, in dependency
   *     order
   */
  private static List<Variable> ignoringInDependencyOrder(List<Variable> vars) {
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
    // Maps each variable that has not been ordered yet to the variables that it must come after.
    Map<Variable, Set<Variable>> remaining = new LinkedHashMap<>();
    for (Variable var : ignoring) {
      Set<Variable> dependencies = new HashSet<>();
      Queue<Variable> worklist = new ArrayDeque<>();
      for (ProperType bound : var.getBounds().findProperLowerAndIgnoringEqualBounds()) {
        worklist.addAll(bound.getOriginInferenceVariables());
      }
      // The instantiation of a variable that is not in `ignoring` can have annotations that come
      // from the instantiation of a variable that is, so follow the dependencies through it.
      while (!worklist.isEmpty()) {
        Variable dependency = worklist.remove();
        if (dependencies.add(dependency) && !ignoring.contains(dependency)) {
          worklist.addAll(dependency.getBounds().getVariablesContainedInBoundOrigins());
        }
      }
      dependencies.retainAll(ignoring);
      dependencies.remove(var);
      remaining.put(var, dependencies);
    }
    List<Variable> ordered = new ArrayList<>(remaining.size());
    while (!remaining.isEmpty()) {
      List<Variable> ready = new ArrayList<>();
      for (Map.Entry<Variable, Set<Variable>> entry : remaining.entrySet()) {
        if (Collections.disjoint(entry.getValue(), remaining.keySet())) {
          ready.add(entry.getKey());
        }
      }
      if (ready.isEmpty()) {
        // Every remaining variable depends, directly or indirectly, on a cycle of remaining
        // variables.  A variable that depends on a cycle but is not in it must come after it, so
        // emit a cycle that depends on no other remaining variable.
        ready = firstIndependentCycle(remaining);
      }
      ordered.addAll(ready);
      remaining.keySet().removeAll(ready);
    }
    return ordered;
  }

  /**
   * Returns the members of the first cycle of {@code dependencies} that depends on no variable
   * outside the cycle: the first variable, in the order of the keys of {@code dependencies}, from
   * which every variable that it reaches reaches it back, together with every variable that it
   * reaches. The result is in the order of the keys of {@code dependencies}.
   *
   * <p>Every variable in {@code dependencies} must depend on another one, so such a cycle exists.
   *
   * @param dependencies a map from each variable to the variables that it depends on; only the
   *     dependencies that are keys of this map are followed
   * @return the members of the first cycle of {@code dependencies} that depends on no variable
   *     outside it, in the order of the keys of {@code dependencies}
   */
  private static List<Variable> firstIndependentCycle(Map<Variable, Set<Variable>> dependencies) {
    for (Variable var : dependencies.keySet()) {
      Set<Variable> reached = reachable(var, dependencies);
      boolean independent = true;
      for (Variable other : reached) {
        if (!reachable(other, dependencies).contains(var)) {
          independent = false;
          break;
        }
      }
      if (independent) {
        List<Variable> cycle = new ArrayList<>();
        for (Variable member : dependencies.keySet()) {
          if (member == var || reached.contains(member)) {
            cycle.add(member);
          }
        }
        return cycle;
      }
    }
    throw new BugInCF("No independent cycle in %s", dependencies);
  }

  /**
   * Returns the keys of {@code dependencies} that {@code start} reaches by following one or more
   * dependencies in {@code dependencies}.
   *
   * @param start a key of {@code dependencies}
   * @param dependencies a map from each variable to the variables that it depends on
   * @return the keys of {@code dependencies} that {@code start} reaches by following one or more
   *     dependencies
   */
  private static Set<Variable> reachable(
      Variable start, Map<Variable, Set<Variable>> dependencies) {
    Set<Variable> reached = new HashSet<>();
    Queue<Variable> worklist = new ArrayDeque<>();
    worklist.add(start);
    while (!worklist.isEmpty()) {
      Set<Variable> next = dependencies.get(worklist.remove());
      if (next == null) {
        continue;
      }
      for (Variable dependency : next) {
        if (dependencies.containsKey(dependency) && reached.add(dependency)) {
          worklist.add(dependency);
        }
      }
    }
    return reached;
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
   * Creates a resolution.
   *
   * @param context the context
   * @param dependencies the dependencies
   */
  private Resolution(Java8InferenceContext context, Dependencies dependencies) {
    this.context = context;
    this.dependencies = dependencies;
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
   * @param as the smallest set of unresolved variables that includes any variable on which a
   *     variable in the set depends
   * @param boundSet current bound set
   * @return current bound set
   */
  private BoundSet resolveSmallestSet(Set<Variable> as, BoundSet boundSet) {
    checkNoFalse(boundSet, "on entry to resolveSmallestSet for", as);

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
    ProperType ti = null;
    // Per JLS 18.4, use RuntimeException only if the bound set contains "throws `variable`" and
    // *each* proper upper bound of `variable` is a supertype of RuntimeException.
    boolean useRuntimeException = variable.getBounds().hasThrowsBound();
    for (ProperType liProperType : upperBounds) {
      TypeMirror li = liProperType.getJavaType();
      if (useRuntimeException) {
        useRuntimeException = context.env.getTypeUtils().isSubtype(context.runtimeException, li);
      }
      if (ti == null) {
        ti = liProperType;
      } else {
        ti = (ProperType) context.inferenceTypeFactory.glb(ti, liProperType);
      }
    }
    if (useRuntimeException) {
      ti = context.inferenceTypeFactory.getRuntimeException();
    }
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
   * type is a type variable, the primary annotations of its lower bound change instead, and its own
   * primary annotations are unchanged.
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
        // annotation of a lower bound from a use whose primary annotation is in H2 only.  A type
        // variable's are lubbed into its lower bound, as below, because replacing its primary
        // annotation would also fix its upper bound.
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
      // primary annotations are changed below, or those of a type variable's lower bound, so the
      // copy keeps the origin.  ProperType#applyInstantiations keeps both kinds of change when it
      // rebuilds the type from its origin (see IgnoredAnnotations#copyPrimaryAnnotations).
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

        AnnotatedTypeVariable lubTV = (AnnotatedTypeVariable) lubProperType.getAnnotatedType();
        Set<? extends AnnotationMirror> newLubAnnos =
            qh.leastUpperBoundsQualifiersOnly(
                lubAnnos, lubTV.getLowerBound().getPrimaryAnnotations());
        lubTV.getLowerBound().replaceAnnotations(newLubAnnos);
      }
    }
    return lubProperType;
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
            Set<? extends AnnotationMirror> newLubAnnos =
                qh.leastUpperBoundsQualifiersOnly(
                    lowerBoundAnnos, lowerBound.getAnnotatedType().getPrimaryAnnotations());
            lowerBound.getAnnotatedType().replaceAnnotations(newLubAnnos);
            lowerBoundAnnos = newLubAnnos;
          } else {
            AnnotatedTypeVariable lubTV = (AnnotatedTypeVariable) lowerBound.getAnnotatedType();
            Set<? extends AnnotationMirror> newLubAnnos =
                qh.leastUpperBoundsQualifiersOnly(
                    lowerBoundAnnos, lubTV.getLowerBound().getPrimaryAnnotations());
            lubTV.getLowerBound().replaceAnnotations(newLubAnnos);
            lowerBoundAnnos = newLubAnnos;
          }
        }
      } else {
        lowerBoundAnnos = Collections.emptySet();
      }

      Set<AbstractType> upperBounds = variable.getBounds().upperBounds();
      // Omit bounds that contain uninstantiated variables outside `as`, such as `alpha` in
      // `variable <: alpha`.  A bound can contain an instantiated variable, in `as` or not, whose
      // instantiation InferenceType#applyInstantiations did not apply, because that instantiation
      // ignores annotations and the result would not be proper.  Such a bound is kept, and
      // getSubsTypeArgs below applies the instantiation.
      //
      // TODO: The annotations at the ignored positions of that instantiation are then treated as
      // real in the bound of the fresh type variable, and they do not change if the instantiation
      // changes later.  Fixing this requires the bound of a fresh type variable to record its
      // ignored positions, like the origin of a ProperType; see the TODO in ProperType#create.
      // Omitting such a bound instead would lose a real constraint on the fresh type variable.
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
          upperBoundAnnos =
              context
                  .typeFactory
                  .getQualifierHierarchy()
                  .greatestLowerBoundsQualifiersOnly(
                      upperBoundAnnos, upperBound.getAnnotatedType().getPrimaryAnnotations());
          upperBound.getAnnotatedType().replaceAnnotations(upperBoundAnnos);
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
}
