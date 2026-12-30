package org.checkerframework.framework.util.typeinference8.bound;

import com.sun.source.tree.ExpressionTree;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.checkerframework.framework.util.typeinference8.constraint.Constraint;
import org.checkerframework.framework.util.typeinference8.constraint.ConstraintSet;
import org.checkerframework.framework.util.typeinference8.constraint.ReductionResult;
import org.checkerframework.framework.util.typeinference8.types.CaptureVariable;
import org.checkerframework.framework.util.typeinference8.types.Dependencies;
import org.checkerframework.framework.util.typeinference8.types.Variable;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext;
import org.checkerframework.framework.util.typeinference8.util.Resolution;
import org.checkerframework.framework.util.typeinference8.util.Theta;
import org.checkerframework.javacutil.BugInCF;
import org.plumelib.util.StringsP;

/**
 * Manages a set of bounds. Bounds are stored in the variable to which they apply, except for
 * capture bounds, which are stored in this class.
 */
public class BoundSet implements ReductionResult {
  /**
   * Max number of incorporation loops. Uses the same constant as {@link
   * com.sun.tools.javac.comp.Infer#MAX_INCORPORATION_STEPS}.
   */
  public static final int MAX_INCORPORATION_STEPS = 10000;

  /** All inference variables in this bound set. */
  private final LinkedHashSet<Variable> variables;

  /** All capture bounds. */
  private final LinkedHashSet<CaptureBound> captures;

  /**
   * The constraints whose reduction has been deferred (see {@link ReductionResult.Deferred}).
   * {@link #reduceDeferred} reduces them.
   */
  private final ConstraintSet deferred;

  /** The context. */
  private final Java8InferenceContext context;

  /**
   * If true, then type argument inference failed because an annotated type could not be inferred.
   */
  public boolean annoInferenceFailed = false;

  /** The error message to report to users. */
  public String errorMsg = "";

  /** True if this bound set contains the false bound. */
  private boolean containsFalse;

  /**
   * True if unchecked conversion was necessary to reduce and incorporate this bound set, and {@link
   * #recordUncheckedConversionFor} has not yet recorded which expression needs that unchecked
   * conversion.
   */
  private boolean pendingUncheckedConversion;

  /**
   * Creates a bound set.
   *
   * @param context the context
   */
  public BoundSet(Java8InferenceContext context) {
    assert context != null;
    this.variables = new LinkedHashSet<>();
    this.captures = new LinkedHashSet<>();
    this.deferred = new ConstraintSet();
    this.context = context;
    this.containsFalse = false;
    this.pendingUncheckedConversion = false;
  }

  /**
   * Copy constructor.
   *
   * @param toCopy bound set to copy
   */
  public BoundSet(BoundSet toCopy) {
    this.context = toCopy.context;
    this.containsFalse = toCopy.containsFalse;
    this.captures = new LinkedHashSet<>(toCopy.captures);
    this.variables = new LinkedHashSet<>(toCopy.variables);
    this.deferred = new ConstraintSet();
    this.deferred.addAll(toCopy.deferred);
    this.pendingUncheckedConversion = toCopy.pendingUncheckedConversion;
    this.annoInferenceFailed = toCopy.annoInferenceFailed;
    this.errorMsg = toCopy.errorMsg;
  }

  /**
   * Saves the current state of the variables so they can be restored if the first attempt at
   * resolution fails.
   */
  public void saveBounds() {
    for (Variable v : variables) {
      v.save();
    }
  }

  /**
   * Restores the bounds to the last saved state. This method is called if the first attempt at
   * resolution fails.
   */
  public void restore() {
    for (Variable v : variables) {
      v.restore();
    }
  }

  /**
   * Creates a new bound set for the variables in theta. (The initial bounds for the variables were
   * added to the variables when theta was created.)
   *
   * @param theta a Map from type variable to inference variable
   * @param context inference context
   * @return initial bounds
   */
  public static BoundSet initialBounds(Theta theta, Java8InferenceContext context) {
    BoundSet boundSet = new BoundSet(context);
    boundSet.variables.addAll(theta.values());
    return boundSet;
  }

  /**
   * Merges {@code newSet} into this bound set. Moves the deferred constraints of {@code newSet} to
   * this bound set, so that each one is reduced only once.
   *
   * @param newSet bound set to merge; this method removes its deferred constraints
   * @return true if the merge changed this bound set
   */
  public boolean merge(BoundSet newSet) {
    boolean changed = captures.addAll(newSet.captures);
    changed |= variables.addAll(newSet.variables);
    containsFalse |= newSet.containsFalse;
    pendingUncheckedConversion |= newSet.pendingUncheckedConversion;
    annoInferenceFailed |= newSet.annoInferenceFailed;
    while (!newSet.deferred.isEmpty()) {
      deferred.add(newSet.deferred.pop());
      changed = true;
    }
    if (this.errorMsg.isEmpty()) {
      this.errorMsg = newSet.errorMsg;
    } else if (!newSet.errorMsg.isEmpty()) {
      this.errorMsg += System.lineSeparator() + newSet.errorMsg;
    }
    return changed;
  }

  /** Adds the false bound to this bound set. */
  public void addFalse() {
    containsFalse = true;
  }

  /**
   * Returns true if this bound set contains false.
   *
   * @return true if this bound set contains false
   */
  public boolean containsFalse() {
    return containsFalse;
  }

  /**
   * Returns true if unchecked conversion was necessary to reduce and incorporate this bound set,
   * and {@link #recordUncheckedConversionFor} has not yet recorded which expression needs that
   * unchecked conversion.
   *
   * @return true if this bound set has pending unchecked conversion
   */
  public boolean hasPendingUncheckedConversion() {
    return pendingUncheckedConversion;
  }

  /**
   * Sets whether this bound set has pending unchecked conversion: unchecked conversion that was
   * necessary to reduce and incorporate this bound set, for which {@link
   * #recordUncheckedConversionFor} has not yet recorded which expression needs it.
   *
   * @param pendingUncheckedConversion true if this bound set has pending unchecked conversion
   */
  public void setPendingUncheckedConversion(boolean pendingUncheckedConversion) {
    this.pendingUncheckedConversion = pendingUncheckedConversion;
  }

  /**
   * If this bound set has pending unchecked conversion, records that {@code expression} needs
   * unchecked conversion. That is, if {@link #hasPendingUncheckedConversion()} is true, adds {@code
   * expression} to {@link Java8InferenceContext#needUncheckedConversion} and sets {@link
   * #hasPendingUncheckedConversion()} to false; otherwise, does nothing.
   *
   * <p>The caller passes the expression whose own arguments gave rise to the pending unchecked
   * conversion; see {@link Java8InferenceContext#needUncheckedConversion}. The return type of that
   * expression's invocation type is erased (JLS 15.12.2.6). Setting {@link
   * #hasPendingUncheckedConversion()} to false prevents an enclosing expression from also being
   * recorded as needing the same unchecked conversion.
   *
   * @param expression a method invocation, class instance creation, or method reference
   * @see Java8InferenceContext#needUncheckedConversion
   */
  public void recordUncheckedConversionFor(ExpressionTree expression) {
    if (pendingUncheckedConversion) {
      context.needUncheckedConversion.add(expression);
      pendingUncheckedConversion = false;
    }
  }

  /**
   * Adds {@code capture} to this bound set.
   *
   * @param capture a capture bound
   */
  public void addCapture(CaptureBound capture) {
    captures.add(capture);
    variables.addAll(capture.getAllVariablesOnLHS());
  }

  /**
   * Returns true if the bound set contains a bound of the form {@code G<..., ai, ...> =
   * capture(G<...>)} for any variable in {@code as}.
   *
   * @param as a collection of variables
   * @return true if the bound set contains a bound of the form {@code G<..., ai, ...> =
   *     capture(G<...>)} for any variable in {@code as}
   */
  public boolean containsCapture(Collection<Variable> as) {
    Set<Variable> lhsVariables = new LinkedHashSet<>();
    for (CaptureBound c : captures) {
      lhsVariables.addAll(c.getAllVariablesOnLHS());
    }
    for (Variable ai : as) {
      if (lhsVariables.contains(ai)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns a list of variables in {@code alphas} that are instantiated.
   *
   * @param alphas a list of variables
   * @return a list of variables in {@code alphas} that are instantiated
   */
  public List<Variable> getInstantiationsInAlphas(Collection<Variable> alphas) {
    List<Variable> list = new ArrayList<>();
    for (Variable var : alphas) {
      if (var.getBounds().hasInstantiation()) {
        list.add(var);
      }
    }
    return list;
  }

  /**
   * Returns a list of all variables in this bound set that are instantiated.
   *
   * @return a list of all variables in this bound set that are instantiated
   */
  public List<Variable> getInstantiatedVariables() {
    List<Variable> list = new ArrayList<>();
    for (Variable var : variables) {
      if (var.getBounds().hasInstantiation()) {
        list.add(var);
      }
    }
    return list;
  }

  /**
   * Resolves all inference variables contained in any bound.
   *
   * @return a list of resolved variables in this bound set
   */
  public List<Variable> resolve() {
    BoundSet b = Resolution.resolve(new ArrayList<>(variables), this, context);
    return b.getInstantiationsInAlphas(variables);
  }

  /**
   * Returns the dependencies between variables. This method has the same side effect on this bound
   * set as {@link #getDependencies(Collection)}.
   *
   * @return the dependencies between variables
   */
  public Dependencies getDependencies() {
    return getDependencies(new ArrayList<>());
  }

  /**
   * Returns the dependencies between all variables in this bound set and in {@code additionalVars}.
   * The {@code additionalVars} are used only to compute the result; they are not added to this
   * bound set.
   *
   * <p>As a side effect, this method adds to this bound set every variable of every {@link Theta}
   * created so far in this inference context. That is how variables created by a nested inference
   * problem become part of this bound set and therefore get resolved by {@link Resolution}; without
   * that side effect, those variables would never be instantiated.
   *
   * @param additionalVars variables to include in the dependency computation, in addition to the
   *     variables of this bound set
   * @return the dependencies between all variables in this bound set and in {@code additionalVars}
   */
  public Dependencies getDependencies(Collection<Variable> additionalVars) {
    // This is a side effect on `variables`; see the method's Javadoc.
    for (Theta t : context.maps.values()) {
      variables.addAll(t.values());
    }
    Dependencies dependencies = new Dependencies();

    // The two rules below apply only to a capture variable for a wildcard, though JLS 18.4 states
    // them for every variable on the left-hand side of a capture bound.  This follows javac:
    // Infer#generateReturnConstraints captures the return type and then adds an inference variable
    // only for a type argument that capture conversion replaced, that is, only for a wildcard,
    // whereas JLS 18.5.2.1 creates one for each of the n type arguments.
    //
    // The difference matters because these rules reverse the usual direction of a dependency.  For
    // a non-wildcard type argument Ai, the bound alphai = Ai holds, so applying them makes every
    // variable contained in Ai's bounds depend on alphai, and those dependencies can create a cycle
    // where javac has none.  See tests/all-systems/Issue7694.java: applying them to the variable
    // that captures `E` in `Collector<E, ?, List<E>>` puts the variable for `Optional.empty()` in
    // the same resolution set as the variable it is a lower bound of, and resolution then discards
    // that lower bound for not being proper.
    for (CaptureBound capture : captures) {
      List<? extends CaptureVariable> lhsVars = capture.getAllVariablesOnLHS();
      Set<Variable> rhsVars = capture.getAllVariablesOnRHS();
      for (Variable var : lhsVars) {
        if (!var.isCapturedWildcard()) {
          continue;
        }
        // An inference variable alpha appearing on the left-hand side of a bound of the
        // form G<..., alpha, ...> = capture(G<...>) depends on the resolution of every
        // other inference variable contained in this bound (on both sides of the = sign).
        dependencies.putOrAddAll(var, rhsVars);
        dependencies.putOrAddAll(var, lhsVars);
      }
    }
    Set<Variable> allVariables = new LinkedHashSet<>(variables);
    allVariables.addAll(additionalVars);
    for (Variable alpha : allVariables) {
      LinkedHashSet<Variable> alphaDependencies =
          new LinkedHashSet<>(alpha.getBounds().getVariablesContainedInBounds());

      if (alpha.isCapturedWildcard()) {
        // If alpha appears on the left-hand side of another bound of the form
        // G<..., alpha, ...> = capture(G<...>), then beta depends on the resolution of
        // alpha.
        for (Variable beta : alphaDependencies) {
          dependencies.putOrAdd(beta, alpha);
        }
      } else {
        for (Variable beta : alphaDependencies) {
          if (!beta.isCaptureVariable() || beta.isCapturedWildcard()) {
            // Beta is not a capture variable, or beta is a capture variable whose type argument to
            // be captured is a wildcard.  In either case, alpha depends on the resolution of beta.
            //
            // The second case is why this method's result includes a dependency on a capture
            // variable for a wildcard.  JLS 18.5.2.1 creates a fresh variable for each type
            // argument of a wildcard-parameterized return type, so a bound such as
            // `G<beta1, beta2> <: alpha` has to make alpha depend on beta1 and beta2.  If this
            // method's result omitted that dependency, then resolution would resolve alpha first,
            // alpha's lower bound `G<beta1, beta2>` would not yet be proper, and alpha would
            // resolve to its upper bound instead.  See tests/all-systems/Issue8053.java.
            dependencies.putOrAdd(alpha, beta);
          }
        }
      }
      // An inference variable alpha depends on the resolution of itself.
      dependencies.putOrAdd(alpha, alpha);
    }

    // Add transitive dependencies
    dependencies.calculateTransitiveDependencies();

    return dependencies;
  }

  /**
   * Incorporates {@code newBounds} into this bound set.
   *
   * <p>Incorporation creates new constraints that are then reduced to a bound set, which is further
   * incorporated into this bound set. Incorporation terminates when the bound set has reached a
   * fixed point. <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.3">JLS 18.3</a>
   * defines this fixed point and further explains incorporation.
   *
   * @param newBounds bounds to incorporate
   * @throws BugInCF if incorporation does not reach a fixed point within {@link
   *     #MAX_INCORPORATION_STEPS} steps
   */
  public void incorporateToFixedPoint(final BoundSet newBounds) {
    this.containsFalse |= newBounds.containsFalse;
    if (this.containsFalse()) {
      return;
    }
    merge(newBounds);
    int count = 0;
    do {
      count++;
      boolean boundsChangeInst = captures.addAll(newBounds.captures);
      // Iterate over a copy of `variables`, because the call to `merge` below may add to
      // `variables`.  Any variable added this way is processed by the next iteration of the
      // enclosing do-while loop, which runs because `boundsChangeInst` is set to true whenever
      // `merge` is called.
      for (Variable alpha : new ArrayList<>(variables)) {
        boundsChangeInst |= alpha.getBounds().applyInstantiationsToBounds();

        while (!alpha.getBounds().constraints.isEmpty()) {
          boundsChangeInst = true;
          merge(alpha.getBounds().constraints.reduceOneStep(context));
          alpha.getBounds().applyInstantiationsToBounds();
        }
      }
      if (!boundsChangeInst) {
        return;
      }

      containsFalse |= newBounds.containsFalse;
      if (!containsFalse && count >= MAX_INCORPORATION_STEPS) {
        // Throw rather than assert, so that this is reported as a
        // "type.argument.inference.crashed" error for this one expression, rather than as an
        // AssertionError that aborts the entire compilation.
        throw new BugInCF(
            "Max incorporation steps (%d) reached without reaching a fixed point: %s",
            MAX_INCORPORATION_STEPS, context.getPathToExpression().getLeaf());
      }
    } while (!containsFalse);
  }

  /**
   * Incorporates this bound set into itself until it reaches a fixed point. Use this method after
   * adding bounds directly to the variables of this bound set, rather than via a {@link BoundSet}
   * that can be passed to {@link #incorporateToFixedPoint}.
   */
  public void reachFixedPoint() {
    incorporateToFixedPoint(new BoundSet(context));
  }

  /**
   * Adds {@code constraint} to the constraints that {@link #reduceDeferred} reduces.
   *
   * @param constraint a constraint whose reduction is deferred
   */
  public void addDeferred(Constraint constraint) {
    deferred.add(constraint);
  }

  /**
   * Reduces each deferred constraint, and incorporates the result into this bound set.
   *
   * <p>Until this method is called, this bound set lacks the bounds that the deferred constraints
   * imply, including those on the Java types of the inference variables. So a client must call this
   * method before it makes any decision that depends on all the bounds, such as before it resolves
   * a variable. A client should otherwise call this method as late as possible, because the bounds
   * from other constraints affect the result of reducing a deferred constraint.
   *
   * <p>Incorporates the result of reducing each constraint before reducing the next one, because
   * those bounds affect the next one too.
   */
  public void reduceDeferred() {
    while (!containsFalse && !deferred.isEmpty()) {
      // This leaves the inference variables in the right-hand side of each deferred constraint, so
      // that reducing the constraint gives them bounds; see Typing#applyInstantiations.
      deferred.applyInstantiations();
      ConstraintSet next = new ConstraintSet(deferred.pop());
      incorporateToFixedPoint(next.reduce(context));
    }
  }

  /**
   * Removes any capture bound that contains any variable in {@code as}.
   *
   * @param as a set of variables
   */
  public void removeCaptures(Set<Variable> as) {
    captures.removeIf((CaptureBound c) -> c.containsAny(as));
  }

  @Override
  public String toString() {
    if (containsFalse) {
      return "FALSE";
    } else if (variables.isEmpty()) {
      return "EMPTY";
    }
    String vars = StringsP.join(", ", getInstantiatedVariables());
    if (vars.isEmpty()) {
      return "No instantiated variables";
    } else {
      return "Instantiated variables: " + vars;
    }
  }
}
