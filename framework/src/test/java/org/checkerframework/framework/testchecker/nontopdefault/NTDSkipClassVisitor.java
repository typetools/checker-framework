package org.checkerframework.framework.testchecker.nontopdefault;

import com.sun.source.tree.ClassTree;
import org.checkerframework.common.basetype.BaseTypeChecker;

/** Skips each class whose simple name starts with "Skipped". */
public class NTDSkipClassVisitor extends NTDVisitor {

  /**
   * Creates an NTDSkipClassVisitor.
   *
   * @param checker the checker that uses this visitor
   */
  public NTDSkipClassVisitor(BaseTypeChecker checker) {
    super(checker);
  }

  @Override
  protected boolean shouldSkipClass(ClassTree tree) {
    return tree.getSimpleName().toString().startsWith("Skipped");
  }
}
