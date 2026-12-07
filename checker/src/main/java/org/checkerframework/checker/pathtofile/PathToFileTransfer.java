package org.checkerframework.checker.pathtofile;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.util.TreeScanner;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.ConditionalTransferResult;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NullLiteralNode;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.flow.CFAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * The transfer function for the {@link PathToFileChecker}.
 *
 * <p>In addition to the standard refinements, it refines {@code p} to {@code @ToFileSupported}
 * where {@code p.getFileSystem()} is known to equal a {@code @ToFileSupported} file system, such as
 * the result of {@code FileSystems.getDefault()}. That is, in each of these examples, it refines
 * {@code p} to {@code @ToFileSupported} at the call to {@code toFile()}:
 *
 * <pre>{@code
 * if (p.getFileSystem() == FileSystems.getDefault()) {
 *   p.toFile();
 * }
 *
 * if (p.getFileSystem() != FileSystems.getDefault()) {
 *   throw new IllegalArgumentException();
 * }
 * p.toFile();
 *
 * if (FileSystems.getDefault().equals(p.getFileSystem())) {
 *   p.toFile();
 * }
 * }</pre>
 *
 * The refinement relies on the default implementation of {@link Path#toFile()}, which succeeds if
 * {@code getFileSystem()} returns the default file system. The refinement is unsound for a path
 * whose class overrides {@code toFile()} to throw even though its {@code getFileSystem()} returns
 * the default file system.
 *
 * <p>For a call to {@code equals()}, the refinement applies only if the receiver is the
 * {@code @ToFileSupported} file system and the argument is {@code p.getFileSystem()}, as in {@code
 * FileSystems.getDefault().equals(p.getFileSystem())}. The default file system does not override
 * {@link Object#equals(Object)}, so that call is true only if the two file systems are the same
 * object. By contrast, {@code p.getFileSystem().equals(FileSystems.getDefault())} calls the {@code
 * equals()} method of {@code p}'s file system, which can return true for a different file system.
 *
 * <p>The refinement does not apply if the other operand of the comparison assigns {@code p}, as in
 * {@code p.getFileSystem() == ((p = zipPath) != null ? defaultFs : defaultFs)}. There, the
 * comparison tests the file system of the old value of {@code p}, not of the new value.
 */
public class PathToFileTransfer extends CFTransfer {

  /** The type factory. */
  private final PathToFileAnnotatedTypeFactory atypeFactory;

  /** The processing environment. */
  private final ProcessingEnvironment env;

  /** The {@link Path#getFileSystem()} method. */
  private final ExecutableElement pathGetFileSystem;

  /** The {@link Object#equals(Object)} method. */
  private final ExecutableElement objectEquals;

  /** The erased {@code java.nio.file.FileSystem} type. */
  private final TypeMirror fileSystemErasure;

  /**
   * Creates a PathToFileTransfer.
   *
   * @param analysis the analysis for this transfer function
   */
  public PathToFileTransfer(CFAnalysis analysis) {
    super(analysis);
    this.atypeFactory = (PathToFileAnnotatedTypeFactory) analysis.getTypeFactory();
    this.env = atypeFactory.getProcessingEnv();
    this.pathGetFileSystem = TreeUtils.getMethod(Path.class, "getFileSystem", 0, env);
    this.objectEquals = TreeUtils.getMethod(Object.class, "equals", 1, env);
    this.fileSystemErasure =
        env.getTypeUtils()
            .erasure(
                TypesUtils.typeFromClass(
                    FileSystem.class, env.getTypeUtils(), env.getElementUtils()));
  }

  @Override
  protected TransferResult<CFValue, CFStore> strengthenAnnotationOfEqualTo(
      TransferResult<CFValue, CFStore> res,
      Node firstNode,
      Node secondNode,
      CFValue firstValue,
      CFValue secondValue,
      boolean notEqualTo) {
    res =
        super.strengthenAnnotationOfEqualTo(
            res, firstNode, secondNode, firstValue, secondValue, notEqualTo);
    return refineGetFileSystemReceiver(res, firstNode, firstValue, secondNode, notEqualTo);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitMethodInvocation(
      MethodInvocationNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitMethodInvocation(n, in);
    if (n.getArguments().size() != 1
        || !ElementUtils.isMethod(n.getTarget().getMethod(), objectEquals, env)) {
      return result;
    }
    Node receiver = n.getTarget().getReceiver();
    if (!TypesUtils.isErasedSubtype(receiver.getType(), fileSystemErasure, env.getTypeUtils())) {
      return result;
    }
    return refineGetFileSystemReceiver(
        result, receiver, in.getValueOfSubNode(receiver), n.getArgument(0), false);
  }

  /**
   * If {@code secondNode} is a call {@code p.getFileSystem()}, {@code firstValue} is
   * {@code @ToFileSupported}, and {@code firstNode} does not assign {@code p}, then returns a
   * result whose then-store (or else-store, if {@code notEqualTo} is true) refines {@code p} to
   * {@code @ToFileSupported}. Otherwise, returns {@code res}.
   *
   * @param res the transfer result so far
   * @param firstNode a node that the comparison compares to {@code secondNode}
   * @param firstValue the abstract value of {@code firstNode}, or null if it is not known
   * @param secondNode a node that might be a call to {@code getFileSystem()}
   * @param notEqualTo true if the comparison is {@code !=}, in which case the refinement goes into
   *     the else-store rather than the then-store
   * @return the transfer result, refined if possible
   */
  private TransferResult<CFValue, CFStore> refineGetFileSystemReceiver(
      TransferResult<CFValue, CFStore> res,
      Node firstNode,
      @Nullable CFValue firstValue,
      Node secondNode,
      boolean notEqualTo) {
    if (firstValue == null
        // The null literal is @ToFileSupported, because @ToFileSupported is the bottom qualifier,
        // but `p.getFileSystem() == null` says nothing about whether p supports toFile().
        || firstNode instanceof NullLiteralNode
        || !AnnotationUtils.containsSame(
            firstValue.getAnnotations(), atypeFactory.toFileSupported())) {
      return res;
    }
    for (Node part : splitAssignments(secondNode)) {
      if (!(part instanceof MethodInvocationNode call)
          || !ElementUtils.isMethod(call.getTarget().getMethod(), pathGetFileSystem, env)) {
        continue;
      }
      JavaExpression pathExpr = JavaExpression.fromNode(call.getTarget().getReceiver());
      if (mightAssign(firstNode, pathExpr)) {
        continue;
      }
      CFStore thenStore = res.getThenStore();
      CFStore elseStore = res.getElseStore();
      if (notEqualTo) {
        elseStore.insertOrRefine(pathExpr, atypeFactory.toFileSupported());
      } else {
        thenStore.insertOrRefine(pathExpr, atypeFactory.toFileSupported());
      }
      res = new ConditionalTransferResult<>(res.getResultValue(), thenStore, elseStore);
    }
    return res;
  }

  /**
   * Returns true if evaluating {@code node} might assign {@code expr} or a part of it. That is,
   * returns true if the tree of {@code node} contains an assignment, compound assignment,
   * increment, or decrement whose target is {@code expr} or a part of {@code expr}, such as {@code
   * a} or {@code i} in {@code a[i]}. Also returns true if {@code node} has no tree.
   *
   * @param node a node
   * @param expr an expression
   * @return true if evaluating {@code node} might assign {@code expr} or a part of it
   */
  private static boolean mightAssign(Node node, JavaExpression expr) {
    Tree tree = node.getTree();
    if (tree == null) {
      return true;
    }
    AssignmentFinder finder = new AssignmentFinder(expr);
    finder.scan(tree, null);
    return finder.found;
  }

  /** Sets {@link #found} if a scanned tree assigns a given expression or a part of it. */
  private static class AssignmentFinder extends TreeScanner<Void, Void> {

    /** The expression whose assignment this scanner looks for. */
    private final JavaExpression expr;

    /** True if a scanned tree assigns {@link #expr} or a part of it. */
    boolean found = false;

    /**
     * Creates an AssignmentFinder.
     *
     * @param expr the expression whose assignment this scanner looks for
     */
    AssignmentFinder(JavaExpression expr) {
      this.expr = expr;
    }

    /**
     * Sets {@link #found} if {@code target} is {@link #expr} or a part of it.
     *
     * @param target the target of an assignment
     */
    private void checkTarget(ExpressionTree target) {
      if (expr.containsSyntacticEqualJavaExpression(JavaExpression.fromTree(target))) {
        found = true;
      }
    }

    @Override
    public Void visitAssignment(AssignmentTree tree, Void p) {
      checkTarget(tree.getVariable());
      return super.visitAssignment(tree, p);
    }

    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree tree, Void p) {
      checkTarget(tree.getVariable());
      return super.visitCompoundAssignment(tree, p);
    }

    @Override
    public Void visitUnary(UnaryTree tree, Void p) {
      switch (tree.getKind()) {
        case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT ->
            checkTarget(tree.getExpression());
        default -> {}
      }
      return super.visitUnary(tree, p);
    }
  }
}
