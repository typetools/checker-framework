package org.checkerframework.checker.mustcall;

import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Name;
import org.checkerframework.checker.mustcall.qual.CreatesMustCallFor;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.cfg.node.ClassNameNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.expression.ViewpointAdaptJavaExpression;
import org.checkerframework.dataflow.util.NodeUtils;
import org.checkerframework.framework.source.SourceChecker;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/**
 * Utility methods to convert targets of {@code @CreatesMustCallFor} annotations to {@link
 * org.checkerframework.dataflow.expression.JavaExpression}s.
 */
public final class CreatesMustCallForToJavaExpression {

  /** Static utility methods only; don't create instances. */
  private CreatesMustCallForToJavaExpression() {}

  /**
   * Returns the elements of the @CreatesMustCallFor annotations on the invoked method, as
   * JavaExpressions. Returns the empty list if the given method has no @CreatesMustCallFor
   * annotation.
   *
   * <p>If any expression is unparsable, this method reports an error and returns the empty list.
   *
   * @param n a method invocation
   * @param atypeFactory the type factory to report errors and parse the expression string
   * @param supplier a type factory that can supply the executable elements for CreatesMustCallFor
   *     and CreatesMustCallFor.List's value elements. Usually, you should just pass atypeFactory
   *     again. The arguments are different so that the given type factory's adherence to both
   *     protocols is checked by the type system.
   * @return the arguments of the method's @CreatesMustCallFor annotation, or an empty list
   */
  public static List<JavaExpression> getCreatesMustCallForExpressionsAtInvocation(
      MethodInvocationNode n,
      GenericAnnotatedTypeFactory<?, ?, ?, ?> atypeFactory,
      CreatesMustCallForElementSupplier supplier) {
    List<JavaExpression> results = new ArrayList<>(1);
    ExecutableElement method = n.getTarget().getMethod();
    List<AnnotationMirror> createsMustCallForAnnos =
        getCreatesMustCallForAnnos(method, atypeFactory, supplier);
    for (AnnotationMirror createsMustCallFor : createsMustCallForAnnos) {
      JavaExpression expr =
          getCreatesMustCallForExpression(
              createsMustCallFor,
              n.getTreePath().getLeaf(),
              method.getSimpleName(),
              atypeFactory,
              supplier,
              s -> atMethodInvocation(s, n, atypeFactory.getChecker()));
      if (expr != null && !results.contains(expr)) {
        results.add(expr);
      }
    }
    return results;
  }

  /**
   * Parses a string as if it were written at the declaration of the invoked method and then
   * viewpoint-adapts the result to the invocation.
   *
   * <p>{@link JavaExpression#fromNode} converts a cast to {@link Unknown}, and a store contains no
   * expression that contains {@code Unknown}. A cast does not change which object an expression
   * denotes, so if the target is a field of a cast receiver or argument, this method ignores the
   * cast. For example, the target "this.f" of {@code ((Sub) this).reset()} is {@code this.f}. If
   * the target is itself a cast receiver or argument, the result is {@code Unknown}.
   *
   * <p>If the target is a field of a qualified {@code Outer.this}, as in "Outer.this.f", then it is
   * a field of an enclosing object of the receiver, not of the receiver. Viewpoint adaptation would
   * replace {@code Outer.this} by the receiver, so this method retains it. A store does not
   * distinguish {@code Outer.this.f} from {@code this.f}, so a client that discards a store's
   * information about the result also discards its information about {@code this.f}, which might be
   * the field that the invocation resets.
   *
   * <p>If the target is {@code super}, the result is a {@link SuperReference}, so that the caller
   * reports it as an error.
   *
   * @param expression a Java expression to parse
   * @param n a method invocation
   * @param checker the checker to use for parsing
   * @return a JavaExpression for {@code expression}
   * @throws JavaExpressionParseException if {@code expression} cannot be parsed
   */
  private static JavaExpression atMethodInvocation(
      String expression, MethodInvocationNode n, SourceChecker checker)
      throws JavaExpressionParseException {
    ExecutableElement method = n.getTarget().getMethod();
    JavaExpression target = StringToJavaExpression.atMethodDecl(expression, method, checker);
    if (target instanceof SuperReference) {
      // Viewpoint adaptation replaces `super` by the receiver of a call such as `obj.reset()`.
      // Retain `super`, so that it is reported as an error.
      return target;
    }
    boolean isFieldOfOuterThis = isFieldOfOuterThis(target, method);
    if (!isFieldOfOuterThis) {
      JavaExpression result = target.atMethodInvocation(n);
      if (result instanceof Unknown || !result.containsUnknown()) {
        return result;
      }
    }
    List<JavaExpression> arguments =
        CollectionsP.mapList(
            CreatesMustCallForToJavaExpression::fromNodeWithoutCasts, n.getArguments());
    if (isFieldOfOuterThis) {
      return ViewpointAdaptJavaExpression.viewpointAdapt(target, arguments);
    }
    JavaExpression receiver = fromNodeWithoutCasts(n.getTarget().getReceiver());
    if (receiver instanceof SuperReference) {
      // Like `JavaExpression.atMethodInvocation`, adapt the callee's `this` to the caller's `this`.
      receiver = new ThisReference(receiver.getType());
    }
    return ViewpointAdaptJavaExpression.viewpointAdapt(target, receiver, arguments);
  }

  /**
   * Returns true if {@code target} is a field, directly or through other fields, of a qualified
   * {@code Outer.this} that denotes an enclosing object of the receiver of {@code method}.
   *
   * @param target a target of a {@code @CreatesMustCallFor} annotation, parsed at the declaration
   *     of {@code method}
   * @param method the method that has the {@code @CreatesMustCallFor} annotation
   * @return true if {@code target} is a field of an enclosing object of the receiver
   */
  private static boolean isFieldOfOuterThis(JavaExpression target, ExecutableElement method) {
    if (!(target instanceof FieldAccess)) {
      return false;
    }
    ThisReference targetThis = target.containedOfClass(ThisReference.class);
    return targetThis != null
        && !Objects.equals(
            TypesUtils.getTypeElement(targetThis.getType()),
            ElementUtils.enclosingTypeElement(method));
  }

  /**
   * Converts a node to a JavaExpression, ignoring casts of the node and of the receivers of field
   * accesses within it.
   *
   * @param node a node
   * @return the JavaExpression for {@code node}
   */
  private static JavaExpression fromNodeWithoutCasts(Node node) {
    node = NodeUtils.removeCasts(node);
    if (node instanceof FieldAccessNode fan
        && !fan.isStatic()
        && !(fan.getReceiver() instanceof ClassNameNode)) {
      return new FieldAccess(fromNodeWithoutCasts(fan.getReceiver()), fan);
    }
    return JavaExpression.fromNode(node);
  }

  /**
   * Returns the elements of the @CreatesMustCallFor annotations on the method declaration, as
   * JavaExpressions. Returns the empty list if the given method has no @CreatesMustCallFor
   * annotation.
   *
   * <p>If any expression is unparsable, this method reports an error and returns the empty list.
   *
   * @param tree a method declaration
   * @param atypeFactory the type factory to report errors and parse the expression string
   * @param supplier a type factory that can supply the executable elements for CreatesMustCallFor
   *     and CreatesMustCallFor.List's value elements. Usually, you should just pass atypeFactory
   *     again. The arguments are different so that the given type factory's adherence to both
   *     protocols is checked by the type system.
   * @return the arguments of the method's @CreatesMustCallFor annotation, or an empty list
   */
  public static List<JavaExpression> getCreatesMustCallForExpressionsAtMethodDeclaration(
      MethodTree tree,
      GenericAnnotatedTypeFactory<?, ?, ?, ?> atypeFactory,
      CreatesMustCallForElementSupplier supplier) {
    List<JavaExpression> results = new ArrayList<>(1);
    ExecutableElement method = TreeUtils.elementFromDeclaration(tree);
    List<AnnotationMirror> createsMustCallForAnnos =
        getCreatesMustCallForAnnos(method, atypeFactory, supplier);
    for (AnnotationMirror createsMustCallFor : createsMustCallForAnnos) {
      JavaExpression expr =
          getCreatesMustCallForExpression(
              createsMustCallFor,
              tree,
              method.getSimpleName(),
              atypeFactory,
              supplier,
              s -> StringToJavaExpression.atMethodBody(s, tree, atypeFactory.getChecker()));
      if (expr != null && !results.contains(expr)) {
        results.add(expr);
      }
    }
    return results;
  }

  /**
   * Returns the {@code CreatesMustCallFor} annotations on a method.
   *
   * @param method the method
   * @param atypeFactory the type factory to use for looking up annotations
   * @param supplier supplier to use to get elements
   * @return the {@code CreatesMustCallFor} annotations
   */
  private static List<AnnotationMirror> getCreatesMustCallForAnnos(
      ExecutableElement method,
      GenericAnnotatedTypeFactory<?, ?, ?, ?> atypeFactory,
      CreatesMustCallForElementSupplier supplier) {
    AnnotationMirror createsMustCallForList =
        atypeFactory.getDeclAnnotation(method, CreatesMustCallFor.List.class);
    List<AnnotationMirror> result = new ArrayList<>();
    if (createsMustCallForList != null) {
      // Handle a set of CreatesMustCallFor annotations.
      result.addAll(
          AnnotationUtils.getElementValueArray(
              createsMustCallForList,
              supplier.getCreatesMustCallForListValueElement(),
              AnnotationMirror.class));
    }
    AnnotationMirror createsMustCallFor =
        atypeFactory.getDeclAnnotation(method, CreatesMustCallFor.class);
    if (createsMustCallFor != null) {
      result.add(createsMustCallFor);
    }
    return result;
  }

  /**
   * Parses a single CreatesMustCallFor annotation. If the target expression cannot be parsed or is
   * {@code super}, issues a createsmustcallfor.target.unparsable error.
   *
   * @param createsMustCallFor a @CreatesMustCallFor annotation
   * @param tree the tree on which to report an error if the annotation cannot be parsed
   * @param methodName name to use in the error message if the annotation cannot be parsed
   * @param atypeFactory the type factory
   * @param supplier a type factory that can supply the executable elements for CreatesMustCallFor
   *     and CreatesMustCallFor.List's value elements. Usually, you should just pass atypeFactory
   *     again. The arguments are different so that the given type factory's adherence to both
   *     protocols is checked by the type system.
   * @param converter function to be used to create JavaExpression; it converts the target {@code
   *     super} to a {@link SuperReference}
   * @return the Java expression representing the target, or null if the target is unparsable or is
   *     {@code super}
   */
  private static @Nullable JavaExpression getCreatesMustCallForExpression(
      AnnotationMirror createsMustCallFor,
      Tree tree,
      Name methodName,
      GenericAnnotatedTypeFactory<?, ?, ?, ?> atypeFactory,
      CreatesMustCallForElementSupplier supplier,
      StringToJavaExpression converter) {
    // Unfortunately, there is no way to avoid passing the default string "this" here. The
    // default must be hard-coded into the client, such as here. That is the price for the
    // efficiency of not having to query the annotation definition (such queries are expensive).
    String targetStrWithoutAdaptation =
        AnnotationUtils.getElementValue(
            createsMustCallFor, supplier.getCreatesMustCallForValueElement(), String.class, "this");
    // TODO: find a way to also check if the target is a known tempvar, and if so return that.
    // That should improve the quality of the error messages we give.
    JavaExpression targetExpr;
    try {
      targetExpr = converter.toJavaExpression(targetStrWithoutAdaptation);
      // A target of `super` is parsable, but it is not permitted; the programmer should write
      // `this`, which denotes the same object.
      if (targetExpr instanceof Unknown || targetExpr instanceof SuperReference) {
        issueUnparsableError(tree, methodName, atypeFactory, targetStrWithoutAdaptation);
        return null;
      }
    } catch (JavaExpressionParseException e) {
      issueUnparsableError(tree, methodName, atypeFactory, targetStrWithoutAdaptation);
      return null;
    }
    return targetExpr;
  }

  /**
   * Issues a createsmustcallfor.target.unparsable error.
   *
   * @param tree the tree on which to report the error
   * @param methodName method name to use in error message
   * @param atypeFactory the type factory to use to issue the error
   * @param unparsable the unparsable string
   */
  private static void issueUnparsableError(
      Tree tree,
      Name methodName,
      GenericAnnotatedTypeFactory<?, ?, ?, ?> atypeFactory,
      String unparsable) {
    atypeFactory
        .getChecker()
        .reportError(tree, "createsmustcallfor.target.unparsable", methodName, unparsable);
  }
}
