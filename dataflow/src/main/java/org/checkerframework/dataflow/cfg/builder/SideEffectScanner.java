package org.checkerframework.dataflow.cfg.builder;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.util.TreeScanner;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.DeconstructorPatternNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.cfg.node.StringConversionNode;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Determines whether evaluating a tree might have a side effect. A call to a method or constructor
 * has a side effect unless the annotation provider considers the method or constructor
 * side-effect-free, which is the same test that a store uses when deciding whether a call undoes
 * flow-sensitive refinement. This includes a call that the source code does not write: matching a
 * deconstruction pattern calls all of the record's accessor methods. This class treats other code
 * as always having a side effect:
 *
 * <ul>
 *   <li>an assignment, a compound assignment, or an increment or decrement;
 *   <li>instantiation of an anonymous class, whose initializers run;
 *   <li>string concatenation, including {@code +=} on a {@code String}, with an operand whose type
 *       is a reference type other than {@code String} or a boxed primitive type, which calls the
 *       operand's {@code toString()} method;
 *   <li>an enhanced {@code for} loop, which calls {@code iterator()}, {@code hasNext()}, and {@code
 *       next()} if it iterates over an {@code Iterable}; and
 *   <li>a try-with-resources statement, which calls {@code close()}.
 * </ul>
 *
 * <p>This class treats an implicit accessor method of a record that was read from a class file as
 * having a side effect, unless a stub file annotates the accessor method as {@code @SideEffectFree}
 * or {@code @Pure}. The reason is that a class file does not indicate whether an accessor method is
 * implicit or explicit, and an explicit accessor method might have a side effect.
 *
 * <p>This class ignores class initialization, which an expression such as a read of a static field
 * can trigger and which can have side effects. A store ignores it too: for example, a read of a
 * static field does not undo flow-sensitive refinement.
 *
 * <p>Evaluating a lambda expression or a class declaration does not run its body, so the body has
 * no side effect.
 *
 * <p>The CFG does not represent the call of {@code toString()} in string conversion as a method
 * invocation, so a store does not reflect its effect. This class distinguishes such a call that
 * might have a side effect. The CFG represents a constructor call, including the initializers of an
 * anonymous class, but if the call throws an exception, a store does not apply its side effects, so
 * this class conservatively treats it the same way. The CFG does not represent the calls of record
 * accessor methods that a deconstruction pattern makes, either, but the transfer function for the
 * {@code instanceof} or {@code case} that contains the pattern applies their effect to the store,
 * so this class does not distinguish them.
 *
 * <p>The entry point is {@link #sideEffects(Tree, AnnotationProvider)}. {@link
 * #nodeMightHaveSideEffects} determines which CFG node of the tree has such a side effect.
 */
/*package-private*/ class SideEffectScanner extends TreeScanner<Void, Void> {

  /** The side effects that evaluating a tree might have. */
  /*package-private*/ enum SideEffects {
    /** Evaluating the tree has no side effect. */
    NONE,
    /**
     * Evaluating the tree might have a side effect, but only one that a store reflects: in code
     * that the CFG represents, such as a method invocation or an assignment, or in a record
     * accessor that a deconstruction pattern calls.
     */
    REPRESENTED,
    /**
     * Evaluating the tree might have a side effect that a store might not reflect, such as in a
     * {@code toString()} method that string conversion calls.
     */
    UNREPRESENTED;

    /**
     * Returns true if evaluating the tree might have a side effect.
     *
     * @return true if evaluating the tree might have a side effect
     */
    /*package-private*/ boolean mightHaveSideEffects() {
      return this != NONE;
    }
  }

  /** The annotation provider, which determines whether a method is side-effect-free. */
  private final AnnotationProvider annotationProvider;

  /** True if a scanned tree might have a side effect. */
  private boolean mightHaveSideEffects = false;

  /**
   * True if a scanned tree might have a side effect that a store might not reflect, such as in a
   * {@code toString()} method that string conversion calls.
   */
  private boolean mightHaveUnrepresentedSideEffects = false;

  /**
   * Creates a SideEffectScanner.
   *
   * @param annotationProvider the annotation provider, which determines whether a method is
   *     side-effect-free
   */
  private SideEffectScanner(AnnotationProvider annotationProvider) {
    this.annotationProvider = annotationProvider;
  }

  /**
   * Returns the side effects that evaluating {@code tree} might have, such as an assignment or a
   * call to a method that is not side-effect-free. Evaluating a lambda expression or a class
   * declaration does not run its body, so this method does not examine the body.
   *
   * @param tree an expression or a pattern
   * @param annotationProvider the annotation provider, which determines whether a method is
   *     side-effect-free
   * @return the side effects that evaluating {@code tree} might have
   */
  /*package-private*/ static SideEffects sideEffects(
      Tree tree, AnnotationProvider annotationProvider) {
    SideEffectScanner scanner = new SideEffectScanner(annotationProvider);
    scanner.scan(tree, null);
    if (scanner.mightHaveUnrepresentedSideEffects) {
      return SideEffects.UNREPRESENTED;
    } else if (scanner.mightHaveSideEffects) {
      return SideEffects.REPRESENTED;
    } else {
      return SideEffects.NONE;
    }
  }

  /**
   * Returns true if evaluating {@code node} itself, not counting its operands, might have a side
   * effect of a kind that {@link #sideEffects} reports. For example, this is true for a call to a
   * method that is not side-effect-free and for an assignment. A side effect of an enhanced {@code
   * for} loop or of a try-with-resources statement occurs at a node for a call to a method such as
   * {@code iterator()} or {@code close()}.
   *
   * @param node a node
   * @param annotationProvider the annotation provider, which determines whether a method is
   *     side-effect-free
   * @return true if evaluating {@code node} might have a side effect
   */
  /*package-private*/ static boolean nodeMightHaveSideEffects(
      Node node, AnnotationProvider annotationProvider) {
    if (node instanceof MethodInvocationNode invocation) {
      return !annotationProvider.isSideEffectFree(invocation.getTarget().getMethod());
    } else if (node instanceof ObjectCreationNode creation) {
      return creation.getClassBody() != null
          || !annotationProvider.isSideEffectFree(TreeUtils.elementFromUse(creation.getTree()));
    } else if (node instanceof AssignmentNode assignment) {
      // A synthetic assignment, such as the one that stores the value of a conditional expression,
      // writes only a compiler-generated local variable, which no other code reads.  So does an
      // assignment to a local variable that only the CFG declares, such as the temporary variable
      // for the selector or the result of a nested switch.  An assignment that the CFG creates for
      // a source increment is not in the source either, but its target is a source variable.
      return !assignment.isSynthetic()
          && !(assignment.getTarget() instanceof LocalVariableNode target && !target.getInSource());
    } else if (node instanceof StringConversionNode conversion) {
      // The CFG converts each operand of string concatenation, including `+=` on a String,
      // immediately after evaluating it and before evaluating the next operand, so the conversion
      // node, not the later StringConcatenateNode, is where toString() runs.
      return stringConversionMightHaveSideEffects(conversion.getOperand().getType());
    } else if (node instanceof DeconstructorPatternNode pattern) {
      // A nested deconstruction pattern has its own node, so examine only this record's accessors.
      return recordAccessorsMightHaveSideEffects(pattern.getType(), annotationProvider);
    } else {
      return false;
    }
  }

  /**
   * Returns true if an accessor method of the given record type is not side-effect-free. Matching a
   * deconstruction pattern calls the record's accessor methods.
   *
   * @param recordType the type of a deconstruction pattern
   * @param annotationProvider the annotation provider, which determines whether a method is
   *     side-effect-free
   * @return true if an accessor method of {@code recordType} is not side-effect-free
   */
  private static boolean recordAccessorsMightHaveSideEffects(
      TypeMirror recordType, AnnotationProvider annotationProvider) {
    TypeElement recordElt = (TypeElement) ((DeclaredType) recordType).asElement();
    for (RecordComponentElement component : recordElt.getRecordComponents()) {
      if (!annotationProvider.isSideEffectFree(component.getAccessor())) {
        return true;
      }
    }
    return false;
  }

  @Override
  public Void scan(Tree tree, Void p) {
    if (tree != null
        && TreeUtils.isDeconstructionPatternTree(tree)
        && recordAccessorsMightHaveSideEffects(TreeUtils.typeOf(tree), annotationProvider)) {
      // Matching a deconstruction pattern calls the record's accessor methods.  The CFG does not
      // represent the calls, but the transfer functions for `instanceof` and `case` apply their
      // side effects to the store, so do not set mightHaveUnrepresentedSideEffects.
      mightHaveSideEffects = true;
    }
    return super.scan(tree, p);
  }

  @Override
  public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
    if (!annotationProvider.isSideEffectFree(TreeUtils.elementFromUse(tree))) {
      mightHaveSideEffects = true;
    }
    return super.visitMethodInvocation(tree, p);
  }

  @Override
  public Void visitNewClass(NewClassTree tree, Void p) {
    // An anonymous class's initializers run when it is instantiated.  The CFG represents a
    // constructor call, and a store applies its side effects if it returns normally, but not if it
    // throws an exception (see CFAbstractTransfer.visitObjectCreation), so conservatively treat
    // them as unrepresented.
    if (tree.getClassBody() != null
        || !annotationProvider.isSideEffectFree(TreeUtils.elementFromUse(tree))) {
      mightHaveSideEffects = true;
      mightHaveUnrepresentedSideEffects = true;
    }
    return super.visitNewClass(tree, p);
  }

  @Override
  public Void visitAssignment(AssignmentTree tree, Void p) {
    mightHaveSideEffects = true;
    return super.visitAssignment(tree, p);
  }

  @Override
  public Void visitCompoundAssignment(CompoundAssignmentTree tree, Void p) {
    mightHaveSideEffects = true;
    // `x += y` is string concatenation if either operand is a String; it calls toString() on each
    // operand that is a reference other than a String (JLS 15.26.2, 5.1.11).  The left-hand side
    // need not be a String:  for `Object o`, `o += ""` converts o.  The CFG does not represent the
    // call.
    TypeMirror varType = TreeUtils.typeOf(tree.getVariable());
    TypeMirror exprType = TreeUtils.typeOf(tree.getExpression());
    if (tree.getKind() == Tree.Kind.PLUS_ASSIGNMENT
        && (TypesUtils.isString(varType) || TypesUtils.isString(exprType))
        && (stringConversionMightHaveSideEffects(varType)
            || stringConversionMightHaveSideEffects(exprType))) {
      mightHaveUnrepresentedSideEffects = true;
    }
    return super.visitCompoundAssignment(tree, p);
  }

  @Override
  public Void visitBinary(BinaryTree tree, Void p) {
    // String concatenation calls toString() on each operand that is a reference (JLS 5.1.11).  The
    // CFG does not represent the call.
    if (tree.getKind() == Tree.Kind.PLUS && TypesUtils.isString(TreeUtils.typeOf(tree))) {
      if (stringConversionMightHaveSideEffects(TreeUtils.typeOf(tree.getLeftOperand()))
          || stringConversionMightHaveSideEffects(TreeUtils.typeOf(tree.getRightOperand()))) {
        mightHaveSideEffects = true;
        mightHaveUnrepresentedSideEffects = true;
      }
    }
    return super.visitBinary(tree, p);
  }

  /**
   * Returns true if string conversion (JLS 5.1.11) of a value of the given type might have a side
   * effect. String conversion of a primitive, a boxed primitive, a {@code String}, or {@code null}
   * has no side effect. String conversion of any other reference calls its {@code toString()}
   * method, which might have a side effect.
   *
   * @param type the type of an operand of string concatenation
   * @return true if string conversion of a value of the given type might have a side effect
   */
  private static boolean stringConversionMightHaveSideEffects(TypeMirror type) {
    return !(type.getKind().isPrimitive()
        || type.getKind() == TypeKind.NULL
        || TypesUtils.isString(type)
        || TypesUtils.isBoxedPrimitive(type));
  }

  @Override
  public Void visitUnary(UnaryTree tree, Void p) {
    switch (tree.getKind()) {
      case POSTFIX_DECREMENT, POSTFIX_INCREMENT, PREFIX_DECREMENT, PREFIX_INCREMENT ->
          mightHaveSideEffects = true;
      default -> {}
    }
    return super.visitUnary(tree, p);
  }

  @Override
  public Void visitEnhancedForLoop(EnhancedForLoopTree tree, Void p) {
    // A loop over an Iterable calls iterator(), hasNext(), and next().
    mightHaveSideEffects = true;
    return super.visitEnhancedForLoop(tree, p);
  }

  @Override
  public Void visitTry(TryTree tree, Void p) {
    if (!tree.getResources().isEmpty()) {
      // A try-with-resources statement calls close().
      mightHaveSideEffects = true;
    }
    return super.visitTry(tree, p);
  }

  @Override
  public Void visitLambdaExpression(LambdaExpressionTree tree, Void p) {
    // Evaluating a lambda expression does not run its body.
    return null;
  }

  @Override
  public Void visitClass(ClassTree tree, Void p) {
    // A class declaration runs no code.
    return null;
  }
}
