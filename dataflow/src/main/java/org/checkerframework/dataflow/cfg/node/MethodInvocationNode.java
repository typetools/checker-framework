package org.checkerframework.dataflow.cfg.node;

import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.javacutil.TreeUtils;
import org.plumelib.util.StringsP;

/**
 * A node for method invocation.
 *
 * <pre>
 *   <em>target(arg1, arg2, ...)</em>
 * </pre>
 *
 * A {@link MethodInvocationNode} might correspond to no AST {@link Tree}, in which case its tree is
 * null. {@link org.checkerframework.dataflow.cfg.builder.CFGTranslationPhaseOne} supplies a tree
 * for each call, even a call that it inserts, such as an unboxing call; but another CFG builder,
 * such as a subclass of {@code CFGTranslationPhaseOne}, might not.
 */
public class MethodInvocationNode extends Node {

  /** The tree for the method invocation. */
  protected final @Nullable MethodInvocationTree tree;

  /**
   * The MethodAccessNode for the method being invoked. Includes the receiver if any. For a static
   * method, the receiver might be a class name.
   */
  protected final MethodAccessNode target;

  /** The arguments of the method invocation. */
  protected final List<Node> arguments;

  /**
   * The tree path to the method invocation. For an invocation that is not in the source code (see
   * {@link #getInSource()}), such as the invocation of {@code iterator()} that an enhanced for loop
   * desugars to, the path to a tree in the source code that is or contains the construct that the
   * invocation implements, such as the enhanced for loop.
   */
  protected final TreePath treePath;

  /**
   * If this MethodInvocationNode is a node for an {@link Iterator#next()} desugared from an
   * enhanced for loop, then the {@code iterExpression} field is the expression in the for loop,
   * e.g., {@code iter} in {@code for(Object o: iter)}.
   *
   * <p>Is set by {@link #setIterableExpression}.
   */
  protected @Nullable ExpressionTree iterableExpression;

  /**
   * If this MethodInvocationNode is a node for an {@link Iterator#next()} desugared from an
   * enhanced for loop, then the {@code enhancedForLoop} field is the {@code EnhancedForLoopTree}
   * AST node.
   *
   * <p>Is set by {@link #setEnhancedForLoop}.
   */
  protected @Nullable EnhancedForLoopTree enhancedForLoop;

  /**
   * Whether a method invocation is a boxing conversion that the CFG builder inserted for an
   * implicit conversion in the source code, or an unboxing call, which the CFG builder inserted or
   * which is written explicitly in the source code.
   */
  public enum BoxingConversion {
    /**
     * The method invocation is neither a boxing conversion that the CFG builder inserted nor an
     * unboxing call.
     */
    NONE,
    /**
     * The method invocation is a boxing conversion that the CFG builder inserted, such as the call
     * to {@code Integer.valueOf()} in {@code Integer i = anInt;}. The only argument of such a call
     * is the value being boxed.
     */
    BOXING,
    /**
     * The method invocation is an unboxing call: a call to the method that unboxes a value of a
     * boxed primitive type, such as {@code Integer.intValue()} (but not {@code
     * Integer.longValue()}). The CFG builder inserts such a call wherever Java unboxes a value
     * implicitly, as the call to {@code intValue()} in {@code int i = anInteger;}, and the source
     * code can contain one explicitly, as in {@code b.booleanValue()}. The receiver of such a call
     * is the value being unboxed.
     *
     * <p>{@link Node#getInSource()} distinguishes the two: it is false for an unboxing conversion
     * that is not written in the source code, and true for an explicit call. Dataflow adapts the
     * qualifiers of an unboxing conversion (see {@code AnnotatedTypeFactory.getUnboxedAnnotations})
     * but not those of an explicit call, which is an ordinary method call. A custom CFG that
     * creates a node for an implicit unboxing conversion must therefore call {@code
     * setInSource(false)} on it, as the built-in CFG builder does.
     */
    UNBOXING
  }

  /**
   * Whether this MethodInvocationNode is a boxing conversion that the CFG builder inserted, or an
   * unboxing call, which the CFG builder inserted or which is written explicitly.
   */
  protected final BoxingConversion boxingConversion;

  /**
   * Creates a MethodInvocationNode that is neither a boxing conversion nor an unboxing call.
   *
   * @param tree the tree for the method invocation
   * @param target the MethodAccessNode for the method being invoked
   * @param arguments arguments of the method invocation
   * @param treePath path to the method invocation; see {@link #getTreePath()}
   */
  public MethodInvocationNode(
      @Nullable MethodInvocationTree tree,
      MethodAccessNode target,
      List<Node> arguments,
      TreePath treePath) {
    this(tree, target, arguments, treePath, BoxingConversion.NONE);
  }

  /**
   * Creates a MethodInvocationNode.
   *
   * @param tree a tree for a method invocation, or null if the method invocation corresponds to no
   *     AST tree
   * @param target the MethodAccessNode for the method being invoked
   * @param arguments the arguments of the method invocation
   * @param treePath the path to the method invocation
   * @param boxingConversion the boxing or unboxing that the method invocation performs, if any; see
   *     {@link BoxingConversion}. For an implicit unboxing conversion, also call {@code
   *     setInSource(false)} on the new node; see {@link BoxingConversion#UNBOXING}.
   */
  public MethodInvocationNode(
      @Nullable MethodInvocationTree tree,
      MethodAccessNode target,
      List<Node> arguments,
      TreePath treePath,
      BoxingConversion boxingConversion) {
    super(tree != null ? TreeUtils.typeOf(tree) : target.getMethod().getReturnType());
    this.tree = tree;
    this.target = target;
    this.arguments = arguments;
    this.treePath = treePath;
    this.boxingConversion = boxingConversion;
  }

  public MethodInvocationNode(MethodAccessNode target, List<Node> arguments, TreePath treePath) {
    this(null, target, arguments, treePath);
  }

  public MethodAccessNode getTarget() {
    return target;
  }

  public List<Node> getArguments() {
    return arguments;
  }

  public Node getArgument(int i) {
    return arguments.get(i);
  }

  /**
   * Returns the tree path to the method invocation. For an invocation that is not in the source
   * code (see {@link #getInSource()}), such as the invocation of {@code iterator()} that an
   * enhanced for loop desugars to, the path to a tree in the source code that is or contains the
   * construct that the invocation implements, such as the enhanced for loop.
   *
   * @return the tree path to the method invocation
   */
  public TreePath getTreePath() {
    return treePath;
  }

  /**
   * If this MethodInvocationNode is a node for an {@link Iterator#next()} desugared from an
   * enhanced for loop, then returns the expression in the for loop, e.g., {@code iter} in {@code
   * for(Object o: iter)}. Otherwise, returns null.
   *
   * @return the iter expression, or null if this is not an {@link Iterator#next()} from an enhanced
   *     for loop
   */
  public @Nullable ExpressionTree getIterableExpression() {
    return iterableExpression;
  }

  /**
   * If this MethodInvocationNode is a node for an {@link Iterator#next()} desugared from an
   * enhanced for loop, then returns the corresponding {@code EnhancedForLoopTree} AST node.
   * Otherwise, returns null.
   *
   * @return the {@code EnhancedForLoopTree}, or null if this is not an {@link Iterator#next()} from
   *     an enhanced for loop
   */
  public @Nullable EnhancedForLoopTree getEnhancedForLoop() {
    return enhancedForLoop;
  }

  /**
   * Sets the iterable expression from a for loop.
   *
   * @param iterableExpression iterable expression
   * @see #getIterableExpression()
   */
  public void setIterableExpression(@Nullable ExpressionTree iterableExpression) {
    this.iterableExpression = iterableExpression;
  }

  /**
   * Sets the enhanced for loop for which {@code this} is the desugared loop update.
   *
   * @param enhancedForLoop the {@code EnhancedForLoopTree}
   * @see #getEnhancedForLoop()
   */
  public void setEnhancedForLoop(@Nullable EnhancedForLoopTree enhancedForLoop) {
    this.enhancedForLoop = enhancedForLoop;
  }

  /**
   * Returns true if this MethodInvocationNode is a boxing conversion that the CFG builder inserted,
   * such as the call to {@code Integer.valueOf()} in {@code Integer i = anInt;}. The only argument
   * of such a call is the value being boxed.
   *
   * @return true if this is a boxing conversion that the CFG builder inserted
   */
  public boolean isBoxing() {
    return boxingConversion == BoxingConversion.BOXING;
  }

  /**
   * Returns true if this MethodInvocationNode is an unboxing call, which the CFG builder inserted
   * (such as the call to {@code intValue()} in {@code int i = anInteger;}) or which is written
   * explicitly (such as {@code b.booleanValue()}). The receiver of such a call is the value being
   * unboxed. {@link #getInSource()} is false for the former and true for the latter.
   *
   * @return true if this is an unboxing call
   * @see BoxingConversion#UNBOXING
   */
  public boolean isUnboxing() {
    return boxingConversion == BoxingConversion.UNBOXING;
  }

  @Override
  public @Nullable MethodInvocationTree getTree() {
    return tree;
  }

  @Override
  public <R, P> R accept(NodeVisitor<R, P> visitor, P p) {
    return visitor.visitMethodInvocation(this, p);
  }

  @Override
  public String toString() {
    return target + "(" + StringsP.join(", ", arguments) + ")";
  }

  @Override
  public boolean equals(@Nullable Object obj) {
    if (!(obj instanceof MethodInvocationNode other)) {
      return false;
    }

    return getTarget().equals(other.getTarget()) && getArguments().equals(other.getArguments());
  }

  @Override
  public int hashCode() {
    return Objects.hash(target, arguments);
  }

  @Override
  @SideEffectFree
  public Collection<Node> getOperands() {
    List<Node> list = new ArrayList<>(1 + arguments.size());
    list.add(target);
    list.addAll(arguments);
    return list;
  }
}
