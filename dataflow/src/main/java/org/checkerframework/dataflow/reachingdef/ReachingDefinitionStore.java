package org.checkerframework.dataflow.reachingdef;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.StringJoiner;
import org.checkerframework.checker.modifiability.qual.Growable;
import org.checkerframework.checker.modifiability.qual.IteratorPolyMod;
import org.checkerframework.checker.modifiability.qual.Shrinkable;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.Store;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.visualize.CFGVisualizer;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.javacutil.BugInCF;

/**
 * A reaching definition store contains a set of reaching definitions represented by
 * ReachingDefinitionNodes.
 */
public class ReachingDefinitionStore implements Store<ReachingDefinitionStore> {

  /** The set of reaching definitions in this store. */
  private final @Growable @Shrinkable @IteratorPolyMod Set<ReachingDefinitionNode> reachingDefSet;

  /** Creates a new ReachingDefinitionStore. */
  public ReachingDefinitionStore() {
    reachingDefSet = new LinkedHashSet<>();
  }

  /**
   * Creates a new ReachingDefinitionStore.
   *
   * @param reachingDefSet a set of reaching definition nodes. The parameter is captured and the
   *     caller should not retain an alias.
   */
  public ReachingDefinitionStore(
      @Growable @Shrinkable @IteratorPolyMod Set<ReachingDefinitionNode> reachingDefSet) {
    this.reachingDefSet = reachingDefSet;
  }

  /**
   * Removes the information of a reaching definition from the reaching definition set.
   *
   * @param defTarget target of a reaching definition
   */
  public void killDef(Node defTarget) {
    // We use `.equals` instead of `==` here to compare value equality
    // rather than reference equality, because if two left-hand side node
    // have same values, we need to kill the old one and replace with the
    // new one.
    reachingDefSet.removeIf(generatedDefNode -> generatedDefNode.def.getTarget().equals(defTarget));
  }

  /**
   * Adds a reaching definition to the reaching definition set.
   *
   * @param def a reaching definition
   */
  public void putDef(ReachingDefinitionNode def) {
    reachingDefSet.add(def);
  }

  @Override
  public boolean equals(@Nullable Object obj) {
    if (!(obj instanceof ReachingDefinitionStore other)) {
      return false;
    }
    return other.reachingDefSet.equals(this.reachingDefSet);
  }

  @Override
  public int hashCode() {
    return this.reachingDefSet.hashCode();
  }

  @Override
  public ReachingDefinitionStore copy() {
    return new ReachingDefinitionStore(new LinkedHashSet<>(reachingDefSet));
  }

  @Override
  public ReachingDefinitionStore leastUpperBound(ReachingDefinitionStore other) {
    LinkedHashSet<ReachingDefinitionNode> reachingDefSetLub =
        new LinkedHashSet<>(this.reachingDefSet.size() + other.reachingDefSet.size());
    reachingDefSetLub.addAll(this.reachingDefSet);
    reachingDefSetLub.addAll(other.reachingDefSet);
    return new ReachingDefinitionStore(reachingDefSetLub);
  }

  @Override
  public ReachingDefinitionStore widenedUpperBound(ReachingDefinitionStore previous) {
    throw new BugInCF("ReachingDefinitionStore.widenedUpperBound was called!");
  }

  @Override
  public boolean canAlias(JavaExpression a, JavaExpression b) {
    return true;
  }

  @Override
  public String visualize(CFGVisualizer<?, ReachingDefinitionStore, ?> viz) {
    String key = "reaching definitions";
    if (reachingDefSet.isEmpty()) {
      return viz.visualizeStoreKeyVal(key, "none");
    }
    StringJoiner sjStoreVal = new StringJoiner(", ", "{ ", " }");
    for (ReachingDefinitionNode reachDefNode : reachingDefSet) {
      sjStoreVal.add(reachDefNode.toString());
    }
    return viz.visualizeStoreKeyVal(key, sjStoreVal.toString());
  }

  @Override
  public String toString() {
    return "ReachingDefinitionStore: " + reachingDefSet.toString();
  }
}
