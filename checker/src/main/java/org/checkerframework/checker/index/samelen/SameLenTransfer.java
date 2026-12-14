package org.checkerframework.checker.index.samelen;

import com.sun.source.tree.MethodTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.index.IndexUtil;
import org.checkerframework.checker.index.qual.SameLen;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.ConditionalTransferResult;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.UnderlyingAST;
import org.checkerframework.dataflow.cfg.node.ArrayCreationNode;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.framework.flow.CFAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationUtils;

/**
 * The transfer function for the SameLen checker. Contains three cases:
 *
 * <ul>
 *   <li>new array: "b = new T[a.length]" implies that b is the same length as a.
 *   <li>length equality: after "if (a.length == b.length)", a and b have the same length.
 *   <li>object equality: after "if (a == b)", a and b have the same length, if they are arrays or
 *       strings.
 * </ul>
 */
public class SameLenTransfer extends CFTransfer {

  /** The annotated type factory. */
  private final SameLenAnnotatedTypeFactory atypeFactory;

  /** Shorthand for atypeFactory.UNKNOWN. */
  private final AnnotationMirror UNKNOWN;

  /**
   * Create a new SameLenTransfer.
   *
   * @param analysis the CFAnalysis
   */
  public SameLenTransfer(CFAnalysis analysis) {
    super(analysis);
    this.atypeFactory = (SameLenAnnotatedTypeFactory) analysis.getTypeFactory();
    this.UNKNOWN = atypeFactory.UNKNOWN;
  }

  /**
   * Gets the receiver sequence of a length access node, or null if {@code lengthNode} is not a
   * length access.
   */
  private @Nullable Node getLengthReceiver(Node lengthNode) {
    if (isArrayLengthAccess(lengthNode)) {
      // lengthNode is a.length
      FieldAccessNode lengthFieldAccessNode = (FieldAccessNode) lengthNode;
      return lengthFieldAccessNode.getReceiver();
    } else if (atypeFactory.getMethodIdentifier().isLengthOfMethodInvocation(lengthNode)) {
      // lengthNode is s.length()
      MethodInvocationNode lengthMethodInvocationNode = (MethodInvocationNode) lengthNode;
      return lengthMethodInvocationNode.getTarget().getReceiver();
    } else {
      return null;
    }
  }

  @Override
  public TransferResult<CFValue, CFStore> visitAssignment(
      AssignmentNode node, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitAssignment(node, in);

    Node exprNode = node.getExpression();
    Node recNode = node.getTarget();

    // Handle b = new T[a.length]
    if (exprNode instanceof ArrayCreationNode acNode) {
      if (acNode.getDimensions().size() == 1) {

        Node lengthNode = acNode.getDimension(0);
        Node lengthNodeReceiver = getLengthReceiver(lengthNode);

        if (lengthNodeReceiver != null) {
          // "new T[a.length]" or "new T[s.length()]" is the right-hand side of the
          // assignment.
          // lengthNode is known to be "lengthNodeReceiver.length" or
          // "lengthNodeReceiver.length()"

          // targetRec is the receiver for the left-hand side of the assignment.
          JavaExpression targetRec = JavaExpression.fromNode(recNode);
          JavaExpression otherRec = JavaExpression.fromNode(lengthNodeReceiver);

          AnnotationMirror lengthNodeAnnotation =
              atypeFactory
                  .getAnnotatedType(lengthNodeReceiver.getTree())
                  .getPrimaryAnnotationInHierarchy(UNKNOWN);

          AnnotationMirror combinedSameLen =
              atypeFactory.createCombinedSameLen(
                  Arrays.asList(targetRec, otherRec), Arrays.asList(UNKNOWN, lengthNodeAnnotation));

          propagateCombinedSameLen(combinedSameLen, node, result.getRegularStore());
          return result;
        }
      }
    }

    AnnotationMirror rightAnno =
        atypeFactory.getAnnotatedType(exprNode.getTree()).getPrimaryAnnotationInHierarchy(UNKNOWN);

    // If the left side of the assignment is an array or a string, then have both the right and
    // left side be SameLen of each other.

    JavaExpression targetRec = JavaExpression.fromNode(recNode);

    JavaExpression exprRec = JavaExpression.fromNode(exprNode);

    if (IndexUtil.isSequenceType(recNode.getType())
        || (rightAnno != null && atypeFactory.areSameByClass(rightAnno, SameLen.class))) {

      AnnotationMirror rightAnnoOrUnknown = rightAnno == null ? UNKNOWN : rightAnno;

      AnnotationMirror combinedSameLen =
          atypeFactory.createCombinedSameLen(
              Arrays.asList(targetRec, exprRec), Arrays.asList(UNKNOWN, rightAnnoOrUnknown));

      propagateCombinedSameLen(combinedSameLen, node, result.getRegularStore());
    }

    return result;
  }

  /**
   * Insert a @SameLen annotation into the store as the SameLen type of each array listed in it.
   *
   * @param sameLenAnno a {@code @SameLen} annotation. Not just an annotation in the SameLen
   *     hierarchy; this annotation must be {@code @SameLen(...)}.
   * @param node the node in the tree where the combination is happening. Used for context.
   * @param store the store to modify
   */
  private void propagateCombinedSameLen(AnnotationMirror sameLenAnno, Node node, CFStore store) {
    TreePath currentPath = atypeFactory.getPath(node.getTree());
    if (currentPath == null) {
      return;
    }
    for (String exprString :
        AnnotationUtils.getElementValueArray(
            sameLenAnno, atypeFactory.sameLenValueElement, String.class)) {
      JavaExpression je;
      try {
        je = atypeFactory.parseJavaExpressionString(exprString, currentPath);
      } catch (JavaExpressionParseException e) {
        // Do not report the error here; that would duplicate the one that DependentTypesHelper
        // issues for the `@SameLen` annotation, whose `value` element is a `@JavaExpression`.
        // Skipping the expression only loses precision.
        continue;
      }
      store.clearValue(je);
      store.insertValue(je, sameLenAnno);
    }
  }

  /** Returns true if node is of the form "someArray.length". */
  private boolean isArrayLengthAccess(Node node) {
    return (node instanceof FieldAccessNode fan
        && fan.getFieldName().equals("length")
        && fan.getReceiver().getType().getKind() == TypeKind.ARRAY);
  }

  /**
   * Handles refinement of equality comparisons. Assumes "a == b" or "a.length == b.length"
   * evaluates to true. The method gives a and b SameLen of each other in the store.
   *
   * <p>Does nothing if an annotation of {@code left} or {@code right} might name a variable that
   * {@code firstOperand} or {@code secondOperand} reassigns, as {@code @SameLen("a")} does in
   * {@code b == choose(a = c, b)}: the annotation might have been computed before the reassignment,
   * so it would describe the old value of the variable.
   *
   * <p>Also does nothing if an expression of {@code left} might name a variable that {@code
   * secondOperand} reassigns, or vice versa, as {@code rows[k]} does in {@code rows[k] == (b =
   * rows[k = m])}: if the expression was evaluated before the reassignment, then afterward it
   * denotes a different sequence than the one that was compared. This check is conservative: it
   * also rejects an expression that was evaluated after the reassignment, because the order of
   * {@code firstOperand} and {@code secondOperand} is not known. Likewise, it does nothing if an
   * operand might reassign a variable that determines which element its own assignment target
   * denotes, as {@code k} does in {@code (rows[k] = ((k = 1) == 1 ? saved : saved)) == saved} (see
   * {@link #mightChangeAssignedTarget}). Expressions that cannot appear in a {@code @SameLen}
   * annotation, such as array creations, are not checked.
   *
   * @param left the first argument to the equality operator, or its sequence
   * @param right the second argument to the equality operator, or its sequence
   * @param firstOperand the first operand of the equality operator
   * @param secondOperand the second operand of the equality operator
   * @param store the store in which to perform refinement
   */
  private void refineEq(
      Node left, Node right, Node firstOperand, Node secondOperand, CFStore store) {
    List<JavaExpression> leftExprs = new ArrayList<>(1);
    List<JavaExpression> rightExprs = new ArrayList<>(1);
    List<AnnotationMirror> annos = new ArrayList<>(2);
    if (!addAssignmentChain(left, leftExprs, annos)
        || !addAssignmentChain(right, rightExprs, annos)) {
      return;
    }
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    if (dependentTypesHelper.mightNameVariableAssignedIn(annos, firstOperand, secondOperand)
        || mightNameVariableAssignedIn(leftExprs, secondOperand)
        || mightNameVariableAssignedIn(rightExprs, firstOperand)) {
      return;
    }
    List<JavaExpression> exprs = new ArrayList<>(leftExprs);
    exprs.addAll(rightExprs);

    AnnotationMirror combinedSameLen = atypeFactory.createCombinedSameLen(exprs, annos);

    propagateCombinedSameLen(combinedSameLen, left, store);
  }

  /**
   * Adds to {@code exprs} the Java expression for each part of {@code node} that {@link
   * #splitAssignments} returns, such as {@code a}, {@code b}, and {@code c} for {@code a = b = c},
   * and adds the SameLen annotation of each part to {@code annos}. Returns false, possibly after
   * adding some parts, if an assignment in the chain might change which variable or element its
   * target denotes (see {@link #mightChangeAssignedTarget}).
   *
   * @param node an operand of an equality operator, or the sequence of such an operand
   * @param exprs the list to which to add the Java expressions; is side-effected by this method
   * @param annos the list to which to add the annotations; is side-effected by this method
   * @return false if an assignment in the chain might change which variable or element its target
   *     denotes
   */
  private boolean addAssignmentChain(
      Node node, List<JavaExpression> exprs, List<AnnotationMirror> annos) {
    Node rest = node;
    boolean outermost = true;
    while (rest instanceof AssignmentNode assignment) {
      Node target = assignment.getTarget();
      JavaExpression expr = JavaExpression.fromNode(target);
      // After an inner assignment of a chain, the outer assignments write their targets, as
      // `cube[0] = ...` does after `cube[0][0] = x` in `cube[0] = cube[0][0] = x`, so for an inner
      // assignment examine the whole chain, including the assignment itself.
      if (mightChangeAssignedTarget(expr, outermost ? assignment.getExpression() : node)) {
        return false;
      }
      exprs.add(expr);
      annos.add(getAnno(target));
      rest = assignment.getExpression();
      outermost = false;
    }
    exprs.add(JavaExpression.fromNode(rest));
    annos.add(getAnno(rest));
    return true;
  }

  /**
   * Returns true if {@code value} might assign a variable that determines which variable or element
   * the assignment target {@code target} denotes: the receiver of a field access, or the array or
   * index of an array access. Java evaluates those before the right-hand side {@code value} of the
   * assignment, so if {@code value} reassigns one of them, then afterward {@code target} denotes a
   * different variable or element than the one that was assigned. For example, in {@code (rows[k] =
   * ((k = 1) == 1 ? saved : saved)) == saved}, the assignment writes {@code rows[0]} if {@code k} is
   * initially 0, but afterward {@code rows[k]} denotes {@code rows[1]}. Assigning the element
   * itself, as in {@code (rows[0] = new int[1]) == saved} or {@code (cube[0][0] = incoming) ==
   * saved}, does not change which element the target denotes, so the caller passes only the
   * right-hand side as {@code value}, not the whole assignment, when nothing else is evaluated
   * after the assignment. An assignment to a local variable, as in {@code (a = saved) == b}, has no
   * such parts. Returns false if {@code target} cannot appear in a {@code @SameLen} annotation.
   *
   * @param target the Java expression for the target of an assignment
   * @param value the right-hand side of the assignment, or a node that contains every assignment
   *     that is evaluated after the target
   * @return true if {@code value} might reassign a variable that determines what {@code target}
   *     denotes
   */
  private boolean mightChangeAssignedTarget(JavaExpression target, Node value) {
    if (target instanceof LocalVariable
        || !SameLenAnnotatedTypeFactory.mayAppearInSameLen(target)) {
      return false;
    }
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    if (target instanceof FieldAccess fieldAccess) {
      return dependentTypesHelper.mightNameVariableAssignedIn(
          fieldAccess.getReceiver().toString(), value);
    } else if (target instanceof ArrayAccess arrayAccess) {
      // Examine the array and the index, not the element:  the assignment to the element itself
      // does not change which element `target` denotes.
      return dependentTypesHelper.mightNameVariableAssignedIn(
              arrayAccess.getArray().toString(), value)
          || dependentTypesHelper.mightNameVariableAssignedIn(
              arrayAccess.getIndex().toString(), value);
    } else {
      return dependentTypesHelper.mightNameVariableAssignedIn(target.toString(), value);
    }
  }

  /**
   * Returns true if one of {@code exprs} that can appear in a {@code @SameLen} annotation might
   * name a variable that {@code operand} assigns. An expression that cannot appear in a {@code
   * SameLen} annotation, such as an array creation, is ignored, because {@link
   * SameLenAnnotatedTypeFactory#createCombinedSameLen} does not add it to the refined annotation.
   *
   * @param exprs Java expressions
   * @param operand an operand of an equality operator
   * @return true if one of {@code exprs} that can appear in a {@code @SameLen} annotation might
   *     name a variable that {@code operand} assigns
   */
  private boolean mightNameVariableAssignedIn(List<JavaExpression> exprs, Node operand) {
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    for (JavaExpression expr : exprs) {
      if (SameLenAnnotatedTypeFactory.mayAppearInSameLen(expr)
          && dependentTypesHelper.mightNameVariableAssignedIn(expr.toString(), operand)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns {@code n}'s annotation from the SameLen hierarchy.
   *
   * <p>analysis.getValue fails if called on an lvalue. However, this method needs to always
   * succeed, even when n is an lvalue. Consider this code:
   *
   * <pre>{@code if ((a = b) == c) {...}}</pre>
   *
   * where a, b, and c are all arrays, and a has type {@code @SameLen("d")}. Afterwards, all three
   * should have the type {@code @SameLen({"a", "b", "c", "d"})}, but in order to accomplish this,
   * this method must return the type of a, which is an lvalue.
   *
   * @param n a node whose SameLen annotation to return
   * @return {@code n}'s annotation from the SameLen hierarchy
   */
  AnnotationMirror getAnno(Node n) {
    if (n.isLValue()) {
      return atypeFactory.getAnnotatedType(n.getTree()).getPrimaryAnnotationInHierarchy(UNKNOWN);
    }
    CFValue cfValue = analysis.getValue(n);
    if (cfValue == null) {
      return UNKNOWN;
    }
    return atypeFactory
        .getQualifierHierarchy()
        .findAnnotationInHierarchy(cfValue.getAnnotations(), UNKNOWN);
  }

  /** Implements the transfer rules for both equal nodes and not-equals nodes. */
  @Override
  protected TransferResult<CFValue, CFStore> strengthenAnnotationOfEqualTo(
      TransferResult<CFValue, CFStore> result,
      Node firstNode,
      Node secondNode,
      CFValue firstValue,
      CFValue secondValue,
      boolean notEqualTo) {
    // If result is a Regular transfer, then the elseStore is a copy of the then store, that is
    // created when getElseStore is called.  So do that before refining any values.
    CFStore elseStore = result.getElseStore();
    CFStore thenStore = result.getThenStore();
    CFStore equalStore = notEqualTo ? elseStore : thenStore;

    Node firstLengthReceiver = getLengthReceiver(firstNode);
    Node secondLengthReceiver = getLengthReceiver(secondNode);

    if (firstLengthReceiver != null && secondLengthReceiver != null) {
      // Refinement in the else store if this is a.length == b.length (or length() in case of
      // strings).
      refineEq(firstLengthReceiver, secondLengthReceiver, firstNode, secondNode, equalStore);
    } else if (IndexUtil.isSequenceType(firstNode.getType())
        || IndexUtil.isSequenceType(secondNode.getType())) {
      refineEq(firstNode, secondNode, firstNode, secondNode, equalStore);
    }

    return new ConditionalTransferResult<>(result.getResultValue(), thenStore, elseStore);
  }

  /** Overridden to ensure that SameLen annotations on method parameters are symmetric. */
  @Override
  protected void addInformationFromPreconditions(
      CFStore info,
      AnnotatedTypeFactory factory,
      UnderlyingAST.CFGMethod method,
      MethodTree methodTree,
      ExecutableElement methodElement) {
    super.addInformationFromPreconditions(info, factory, method, methodTree, methodElement);

    List<? extends VariableTree> paramTrees = methodTree.getParameters();
    int numParams = paramTrees.size();
    List<String> paramNames = new ArrayList<>(numParams);
    List<AnnotatedTypeMirror> params = new ArrayList<>(numParams);

    for (VariableTree tree : paramTrees) {
      paramNames.add(tree.getName().toString());
      params.add(atypeFactory.getAnnotatedType(tree));
    }

    for (int index = 0; index < numParams; index++) {

      // If the parameter has a samelen annotation, then look for other parameters in that
      // annotation and propagate default the other annotation so that it is symmetric.
      AnnotatedTypeMirror atm = params.get(index);
      AnnotationMirror sameLenAnno = atm.getPrimaryAnnotation(SameLen.class);
      if (sameLenAnno == null) {
        continue;
      }

      List<String> values =
          AnnotationUtils.getElementValueArray(
              sameLenAnno, atypeFactory.sameLenValueElement, String.class);
      for (String value : values) {
        int otherParamIndex = paramNames.indexOf(value);
        if (otherParamIndex == -1) {
          continue;
        }

        // the SameLen value is in the list of params, so modify the type of
        // that param in the store
        AnnotationMirror newSameLen =
            atypeFactory.createSameLen(Collections.singletonList(paramNames.get(index)));
        JavaExpression otherParamRec =
            JavaExpression.fromVariableTree(paramTrees.get(otherParamIndex));
        info.insertValuePermitNondeterministic(otherParamRec, newSameLen);
      }
    }
  }
}
