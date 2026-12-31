package org.checkerframework.common.accumulation;

import com.sun.source.tree.Tree;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFAbstractValue;
import org.checkerframework.javacutil.AnnotationMirrorSet;

/**
 * This class only contains boilerplate code to permit AccumulationValue's accumulatedValues
 * functionality to interact with the rest of an accumulation type system.
 */
public class AccumulationAnalysis
    extends CFAbstractAnalysis<AccumulationValue, AccumulationStore, AccumulationTransfer> {

  /**
   * Constructs an AccumulationAnalysis.
   *
   * @param checker the checker
   * @param factory the type factory
   */
  public AccumulationAnalysis(BaseTypeChecker checker, AccumulationAnnotatedTypeFactory factory) {
    super(checker, factory);
  }

  @Override
  public AccumulationStore createEmptyStore(boolean sequentialSemantics) {
    return new AccumulationStore(this, sequentialSemantics);
  }

  @Override
  public AccumulationStore createCopiedStore(AccumulationStore accumulationStore) {
    return new AccumulationStore(accumulationStore);
  }

  @Override
  public @Nullable AccumulationValue createAbstractValue(
      AnnotationMirrorSet annotations, TypeMirror underlyingType) {
    if (!CFAbstractValue.hasAnnotationFromEveryHierarchy(
        annotations, underlyingType, atypeFactory)) {
      return null;
    }
    return new AccumulationValue(this, annotations, underlyingType);
  }

  /**
   * Returns the tree of the node that the analysis is currently handling.
   *
   * @return the tree of the node that the analysis is currently handling, or null if the analysis
   *     is not running or the node has no tree
   */
  /*package-private*/ @Nullable Tree getCurrentNodeTree() {
    return currentNode == null ? null : currentNode.getTree();
  }
}
