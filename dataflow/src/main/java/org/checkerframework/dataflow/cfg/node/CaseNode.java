package org.checkerframework.dataflow.cfg.node;

import com.sun.source.tree.CaseTree;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.lang.model.type.TypeKind;
import javax.lang.model.util.Types;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.plumelib.util.StringsP;

/**
 * A node for a case in a switch statement. Although a case has no abstract value, it can imply
 * facts about the abstract values of its operands.
 *
 * <pre>
 *   case <em>constant</em>:
 * </pre>
 */
public class CaseNode extends Node {

  /** The tree for this node. */
  protected final CaseTree tree;

  /**
   * The Node for the assignment of the switch selector expression to a synthetic local variable.
   */
  protected final AssignmentNode selectorExprAssignment;

  /**
   * The nodes for this case's labels, which the switch matches the selector expression against; see
   * {@link #getCaseOperands()}.
   */
  protected final List<Node> caseExprs;

  /** True if the CFG omits the test of this case's labels; see {@link #labelsUntested()}. */
  protected final boolean labelsUntested;

  /**
   * True if code that might have side effects can run between the evaluation of the switch selector
   * expression and this node; see {@link #sideEffectSinceSelector()}.
   */
  protected final boolean sideEffectSinceSelector;

  /**
   * True if code that might have side effects, and whose effects a store might not reflect, can run
   * between the evaluation of the switch selector expression and this node; see {@link
   * #unrepresentedSideEffectSinceSelector()}.
   */
  protected final boolean unrepresentedSideEffectSinceSelector;

  /**
   * True if testing this case's labels might have a side effect: that is, if a record accessor that
   * a record pattern among the labels invokes, directly or through a nested record pattern, is not
   * side-effect-free. See {@link #labelsMightHaveSideEffects()}.
   */
  protected final boolean labelsMightHaveSideEffects;

  /**
   * True if this case's guard might have a side effect; see {@link #guardMightHaveSideEffects()}.
   */
  protected final boolean guardMightHaveSideEffects;

  /**
   * The nodes of this case's guard that might have a side effect, or null if they are unknown; see
   * {@link #getGuardSideEffectNodes()}. An identity set, because the guard might contain distinct
   * nodes that are equal.
   */
  protected @Nullable Set<Node> guardSideEffectNodes = Collections.emptySet();

  /**
   * Creates a new CaseNode.
   *
   * @param tree the tree for this node
   * @param selectorExprAssignment the Node for the assignment of the switch selector expression to
   *     a synthetic local variable
   * @param caseExprs the nodes for this case's labels, which the switch matches the selector
   *     expression against
   * @param labelsUntested true if the CFG omits the test of this case's labels; see {@link
   *     #labelsUntested()}
   * @param sideEffectSinceSelector true if code that might have side effects can run between the
   *     evaluation of the switch selector expression and this node; see {@link
   *     #sideEffectSinceSelector()}
   * @param unrepresentedSideEffectSinceSelector true if code that might have side effects, and
   *     whose effects a store might not reflect, can run between the evaluation of the switch
   *     selector expression and this node; see {@link #unrepresentedSideEffectSinceSelector()}
   * @param labelsMightHaveSideEffects true if testing this case's labels might have a side effect;
   *     see {@link #labelsMightHaveSideEffects()}
   * @param guardMightHaveSideEffects true if this case's guard might have a side effect; see {@link
   *     #guardMightHaveSideEffects()}
   * @param types a factory of utility methods for operating on types
   */
  public CaseNode(
      CaseTree tree,
      AssignmentNode selectorExprAssignment,
      List<Node> caseExprs,
      boolean labelsUntested,
      boolean sideEffectSinceSelector,
      boolean unrepresentedSideEffectSinceSelector,
      boolean labelsMightHaveSideEffects,
      boolean guardMightHaveSideEffects,
      Types types) {
    super(types.getNoType(TypeKind.NONE));
    this.tree = tree;
    this.selectorExprAssignment = selectorExprAssignment;
    this.caseExprs = caseExprs;
    this.labelsUntested = labelsUntested;
    this.sideEffectSinceSelector = sideEffectSinceSelector;
    this.unrepresentedSideEffectSinceSelector = unrepresentedSideEffectSinceSelector;
    this.labelsMightHaveSideEffects = labelsMightHaveSideEffects;
    this.guardMightHaveSideEffects = guardMightHaveSideEffects;
  }

  /**
   * Returns the Node for the assignment of the switch selector expression to a synthetic local
   * variable. This is used to refine the type of the switch selector expression in a case block.
   *
   * @return the assignment of the switch selector expression to a synthetic local variable
   */
  public AssignmentNode getSwitchOperand() {
    return selectorExprAssignment;
  }

  /**
   * Returns the nodes for this case's labels. A label is a constant or pattern after {@code case},
   * such as {@code RED} or {@code GREEN} in {@code case RED, GREEN ->}. Since Java 12, a case can
   * have multiple labels.
   *
   * @return the nodes for this case's labels
   */
  public List<Node> getCaseOperands() {
    return caseExprs;
  }

  /**
   * Returns true if the CFG omits the test of this case's labels (see {@link #getCaseOperands()}).
   * This concerns only the labels of this one case, not the labels of the switch's other cases. If
   * this is true, the CFG has no branch from this node to the next case: the normal
   * (non-exceptional) successor of this node is always the guard or the case body, as if one of
   * this case's labels matched.
   *
   * <p>This is true if this case's single label matches every value of the switch selector
   * expression that is tested against it.
   *
   * <p>This is also true for the last case of an exhaustive switch that has no default case. Java
   * requires a switch expression or an enhanced switch statement (JLS 14.11.2) to be exhaustive:
   * the labels of all its cases, together, must cover every value of the selector expression's
   * type. Control reaches the last case only if no earlier case matched, so the last case's labels
   * match every value that reaches it, except for a value in the switch's remainder (JLS
   * 14.11.1.1), which matches no label of any case. Examples are an enum constant or a permitted
   * subclass that was added after the switch was compiled, and a record whose component is null
   * when the corresponding nested pattern is a record pattern: {@code new Outer(null)} does not
   * match {@code case Outer(Inner(var x))}. Such a value causes the switch to throw an exception,
   * which is an exceptional successor of this node. The exception is a MatchException if the source
   * version is 21 or later. Otherwise, it is an IncompatibleClassChangeError, which the code that
   * javac generates throws for those source versions: for example, for an exhaustive switch over an
   * enum compiled for Java 17, given a constant that was added to the enum after the switch was
   * compiled. If the exception type is not available, the CFG has no such exceptional successor.
   * Therefore, a true result does not guarantee that this node has a MatchException successor.
   *
   * <p>A false result means only that the CFG tests this case's labels, not that they can fail to
   * match. For example, given an enum with constants {@code A} and {@code B}, {@code case A, B}
   * matches every value of the selector expression, but if a {@code default} case follows it, then
   * the CFG tests it and this method returns false.
   *
   * @return true if the CFG omits the test of this case's labels
   */
  public boolean labelsUntested() {
    return labelsUntested;
  }

  /**
   * Returns true if code that might have side effects can run between the evaluation of the switch
   * selector expression and this node, including while this case's labels are tested. Such code is
   * the guard of an earlier case, or a record accessor that a deconstruction pattern of this case
   * or an earlier case invokes. (The CFG does not represent the record accessor calls.)
   *
   * <p>If so, that code might have changed the value of the switch selector expression (the
   * right-hand side of {@link #getSwitchOperand()}), which then might no longer denote the value
   * that the switch tests. For example, the code might assign a field that is the selector
   * expression. Then, a fact about the value that was tested against the case expressions need not
   * hold for the selector expression. The synthetic variable (the left-hand side of {@link
   * #getSwitchOperand()}) always denotes the tested value: if that value is a reference, the
   * synthetic variable still refers to the same object. However, the code might also mutate that
   * object, so a fact about the object's mutable state, such as that a list is non-empty, need not
   * hold for the synthetic variable either.
   *
   * @return true if code that might have side effects can run between the evaluation of the switch
   *     selector expression and this node
   */
  public boolean sideEffectSinceSelector() {
    return sideEffectSinceSelector;
  }

  /**
   * Returns true if code that might have side effects, and whose effects a store might not reflect,
   * can run between the evaluation of the switch selector expression and this node. An example is
   * the call to {@code toString()} that a string conversion makes, which the CFG does not
   * represent. Such code also includes a call to a constructor that is not side-effect-free: the
   * CFG represents the call, but a store does not apply its side effects if it throws an exception.
   * A store's value for the synthetic variable (the left-hand side of {@link #getSwitchOperand()})
   * or for the selector expression might be stale: for example, {@code toString()} might mutate the
   * object that the switch tests. If this is true, then {@link #sideEffectSinceSelector()} is also
   * true.
   *
   * <p>Such code does not include a call to a record accessor, which a record pattern makes. The
   * CFG does not represent the call, but the transfer function for the {@code instanceof} or the
   * {@code case} that contains the record pattern must apply the call's effect to the store.
   *
   * @return true if code that might have side effects, and whose effects a store might not reflect,
   *     can run between the evaluation of the switch selector expression and this node
   */
  public boolean unrepresentedSideEffectSinceSelector() {
    return unrepresentedSideEffectSinceSelector;
  }

  /**
   * Returns true if testing this case's labels might have a side effect: that is, if a record
   * accessor that a record pattern among the labels invokes, directly or through a nested record
   * pattern, is not side-effect-free. The record pattern invokes the accessors even if the match
   * fails. The CFG does not represent the accessor calls, so a transfer function must account for
   * their effect at this node. If this method returns true, so does {@link
   * #sideEffectSinceSelector()}.
   *
   * @return true if testing this case's labels might have a side effect
   */
  public boolean labelsMightHaveSideEffects() {
    return labelsMightHaveSideEffects;
  }

  /**
   * Returns true if this case has a guard that might have a side effect. The guard runs after this
   * node, if one of this case's labels matches. If this method returns true, then {@link
   * #sideEffectSinceSelector()} returns true for every later case of the switch.
   *
   * @return true if this case's guard might have a side effect
   */
  public boolean guardMightHaveSideEffects() {
    return guardMightHaveSideEffects;
  }

  /**
   * Returns the nodes of this case's guard that might have a side effect, such as a call to a
   * method that is not side-effect-free or an assignment. Each side effect of the guard occurs
   * while one of these nodes is evaluated, so a transfer function can account for a side effect at
   * the node where it occurs. The result is empty if {@link #guardMightHaveSideEffects()} is false.
   * The result is null if a side effect of the guard might occur at no node of the CFG; then a
   * transfer function must account for the side effects before the guard runs.
   *
   * @return the nodes of this case's guard that might have a side effect, or null if they are
   *     unknown
   */
  public @Nullable Set<Node> getGuardSideEffectNodes() {
    return guardSideEffectNodes;
  }

  /**
   * Sets the nodes of this case's guard that might have a side effect; see {@link
   * #getGuardSideEffectNodes()}. The CFG builder calls this after it builds the nodes of the guard,
   * which follow this node.
   *
   * @param guardSideEffectNodes the nodes of this case's guard that might have a side effect, or
   *     null if they are unknown
   */
  public void setGuardSideEffectNodes(@Nullable Set<Node> guardSideEffectNodes) {
    this.guardSideEffectNodes =
        guardSideEffectNodes == null ? null : Collections.unmodifiableSet(guardSideEffectNodes);
  }

  @Override
  public CaseTree getTree() {
    return tree;
  }

  @Override
  public <R, P> R accept(NodeVisitor<R, P> visitor, P p) {
    return visitor.visitCase(this, p);
  }

  @Override
  public String toString() {
    return "case "
        + StringsP.join(", ", getCaseOperands())
        + ":"
        + (labelsUntested ? " (labels untested)" : "");
  }

  @Override
  public boolean equals(@Nullable Object obj) {
    if (!(obj instanceof CaseNode other)) {
      return false;
    }
    return getSwitchOperand().equals(other.getSwitchOperand())
        && getCaseOperands().equals(other.getCaseOperands())
        && labelsUntested == other.labelsUntested
        && sideEffectSinceSelector == other.sideEffectSinceSelector
        && unrepresentedSideEffectSinceSelector == other.unrepresentedSideEffectSinceSelector
        && labelsMightHaveSideEffects == other.labelsMightHaveSideEffects
        && guardMightHaveSideEffects == other.guardMightHaveSideEffects;
  }

  @Override
  public int hashCode() {
    return Objects.hash(
        getSwitchOperand(),
        getCaseOperands(),
        labelsUntested,
        sideEffectSinceSelector,
        unrepresentedSideEffectSinceSelector,
        labelsMightHaveSideEffects,
        guardMightHaveSideEffects);
  }

  @Override
  @SideEffectFree
  public Collection<Node> getOperands() {
    List<Node> caseOperands = getCaseOperands();
    ArrayList<Node> operands = new ArrayList<>(caseOperands.size() + 1);
    operands.add(getSwitchOperand());
    operands.addAll(caseOperands);
    return operands;
  }
}
