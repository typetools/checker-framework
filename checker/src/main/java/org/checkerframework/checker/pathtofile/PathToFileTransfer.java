package org.checkerframework.checker.pathtofile;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.util.TreeScanner;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.List;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.ConditionalTransferResult;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.EqualToNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NotEqualNode;
import org.checkerframework.dataflow.cfg.node.NullLiteralNode;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.MethodCall;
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
 * <p>The refinement does not apply if an assignment in the other operand of the comparison might
 * change the value of {@code p}, as in {@code p.getFileSystem() == ((p = zipPath) != null ?
 * defaultFs : defaultFs)}. There, the comparison tests the file system of the old value of {@code
 * p}, not of the new value. Likewise, the refinement does not apply if {@code p} is an expression
 * that other code can assign, such as a non-final field, and an operand that is evaluated after
 * {@code p.getFileSystem()} calls a method or constructor that is not side-effect-free.
 */
public class PathToFileTransfer extends CFTransfer {

  /** The type factory. */
  private final PathToFileAnnotatedTypeFactory atypeFactory;

  /** The processing environment. */
  private final ProcessingEnvironment env;

  /** The {@link Path#getFileSystem()} method. */
  private final ExecutableElement pathGetFileSystem;

  /** The {@link FileSystems#getDefault()} method. */
  private final ExecutableElement fileSystemsGetDefault;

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
    this.fileSystemsGetDefault = TreeUtils.getMethod(FileSystems.class, "getDefault", 0, env);
    this.objectEquals = TreeUtils.getMethod(Object.class, "equals", 1, env);
    this.fileSystemErasure =
        env.getTypeUtils()
            .erasure(
                TypesUtils.typeFromClass(
                    FileSystem.class, env.getTypeUtils(), env.getElementUtils()));
  }

  @Override
  public TransferResult<CFValue, CFStore> visitEqualTo(
      EqualToNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitEqualTo(n, in);
    return refineComparison(result, n.getLeftOperand(), n.getRightOperand(), in, false);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitNotEqual(
      NotEqualNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitNotEqual(n, in);
    return refineComparison(result, n.getLeftOperand(), n.getRightOperand(), in, true);
  }

  /**
   * If either operand of a {@code ==} or {@code !=} comparison is a call {@code p.getFileSystem()},
   * refines {@code p} if possible.
   *
   * @param res the transfer result so far
   * @param left the left operand, which is evaluated first
   * @param right the right operand
   * @param in the transfer input for the comparison
   * @param notEqualTo true if the comparison is {@code !=}
   * @return the transfer result, refined if possible
   */
  private TransferResult<CFValue, CFStore> refineComparison(
      TransferResult<CFValue, CFStore> res,
      Node left,
      Node right,
      TransferInput<CFValue, CFStore> in,
      boolean notEqualTo) {
    CFValue leftValue = in.getValueOfSubNode(left);
    CFValue rightValue = in.getValueOfSubNode(right);
    res = refineGetFileSystemReceiver(res, left, leftValue, right, false, notEqualTo);
    return refineGetFileSystemReceiver(res, right, rightValue, left, true, notEqualTo);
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
    // The receiver is evaluated before the argument.
    return refineGetFileSystemReceiver(
        result, receiver, in.getValueOfSubNode(receiver), n.getArgument(0), false, false);
  }

  /**
   * If {@code secondNode} is a call {@code p.getFileSystem()}, {@code firstValue} is
   * {@code @ToFileSupported}, and evaluating {@code firstNode} cannot make {@code p} differ from
   * the path whose file system was compared, then returns a result whose then-store (or else-store,
   * if {@code notEqualTo} is true) refines {@code p} to {@code @ToFileSupported}. Otherwise,
   * returns {@code res}.
   *
   * @param res the transfer result so far
   * @param firstNode a node that the comparison compares to {@code secondNode}
   * @param firstValue the abstract value of {@code firstNode}, or null if it is not known
   * @param secondNode a node that might be a call to {@code getFileSystem()}
   * @param firstIsEvaluatedLater true if {@code firstNode} is evaluated after {@code secondNode}
   * @param notEqualTo true if the comparison is {@code !=}, in which case the refinement goes into
   *     the else-store rather than the then-store
   * @return the transfer result, refined if possible
   */
  private TransferResult<CFValue, CFStore> refineGetFileSystemReceiver(
      TransferResult<CFValue, CFStore> res,
      Node firstNode,
      @Nullable CFValue firstValue,
      Node secondNode,
      boolean firstIsEvaluatedLater,
      boolean notEqualTo) {
    if (firstValue == null
        // The null literal is @ToFileSupported, because @ToFileSupported is the bottom qualifier,
        // but `p.getFileSystem() == null` says nothing about whether p supports toFile().
        || firstNode instanceof NullLiteralNode
        || !AnnotationUtils.containsSame(
            firstValue.getAnnotations(), atypeFactory.toFileSupported())
        // Without a tree, there is no way to determine what evaluating firstNode changes.
        || !(firstNode.getTree() instanceof ExpressionTree firstTree)) {
      return res;
    }
    for (Node part : splitAssignments(secondNode)) {
      if (!(part instanceof MethodInvocationNode call)
          || !ElementUtils.isMethod(call.getTarget().getMethod(), pathGetFileSystem, env)) {
        continue;
      }
      JavaExpression pathExpr = JavaExpression.fromNode(call.getTarget().getReceiver());
      if (mightAssignTo(pathExpr, List.of(firstTree))) {
        continue;
      }
      if (firstIsEvaluatedLater
          // The result of a method call might depend on any field.
          && (pathExpr.isAssignableByOtherCode() || pathExpr.containsOfClass(MethodCall.class))
          && mightCallSideEffectingMethod(firstTree)) {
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
   * Returns true if evaluating the given expression might call a method or constructor that is not
   * side-effect-free.
   *
   * @param tree an expression
   * @return true if evaluating {@code tree} might call a method or constructor that is not
   *     side-effect-free
   */
  private boolean mightCallSideEffectingMethod(ExpressionTree tree) {
    return Boolean.TRUE.equals(new SideEffectingCallScanner().scan(tree, null));
  }

  /**
   * A scanner that returns true if evaluating a tree might call a method or constructor that is not
   * side-effect-free. The bodies of lambda expressions are not evaluated when the lambda expression
   * is. A scan of a leaf, such as a literal, returns null.
   */
  private class SideEffectingCallScanner extends TreeScanner<Boolean, Void> {

    /** Creates a SideEffectingCallScanner. */
    SideEffectingCallScanner() {}

    @Override
    public Boolean reduce(@Nullable Boolean r1, @Nullable Boolean r2) {
      return Boolean.TRUE.equals(r1) || Boolean.TRUE.equals(r2);
    }

    @Override
    public Boolean visitMethodInvocation(MethodInvocationTree tree, Void p) {
      ExecutableElement method = TreeUtils.elementFromUse(tree);
      // FileSystems.getDefault() does not assign any variable that a client can access.
      if (!ElementUtils.isMethod(method, fileSystemsGetDefault, env)
          && !atypeFactory.isSideEffectFree(method)) {
        return true;
      }
      return super.visitMethodInvocation(tree, p);
    }

    // The constructor of an anonymous class is not annotated as side-effect-free, so this method
    // returns true for an anonymous class, whose initializers might have side effects.
    @Override
    public Boolean visitNewClass(NewClassTree tree, Void p) {
      if (tree.getClassBody() != null
          || !atypeFactory.isSideEffectFree(TreeUtils.elementFromUse(tree))) {
        return true;
      }
      return super.visitNewClass(tree, p);
    }

    @Override
    public Boolean visitLambdaExpression(LambdaExpressionTree tree, Void p) {
      return false;
    }

    // A local class declaration, as in a switch expression, does not evaluate any of its members.
    @Override
    public Boolean visitClass(ClassTree tree, Void p) {
      return false;
    }

    // An annotation, such as one in the type of a cast, is not evaluated.
    @Override
    public Boolean visitAnnotation(AnnotationTree tree, Void p) {
      return false;
    }
  }
}
