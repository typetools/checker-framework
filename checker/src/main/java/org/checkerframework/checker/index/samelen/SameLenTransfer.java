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
import javax.lang.model.element.VariableElement;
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
                  Arrays.asList(targetRec, otherRec),
                  Arrays.asList(
                      UNKNOWN, lengthNodeAnnotation == null ? UNKNOWN : lengthNodeAnnotation));
          combinedSameLen = removeNamesOfOldValue(combinedSameLen, targetRec, null, node);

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
      combinedSameLen = removeNamesOfOldValue(combinedSameLen, targetRec, exprRec, node);

      propagateCombinedSameLen(combinedSameLen, node, result.getRegularStore());
    }

    return result;
  }

  /**
   * Returns a copy of {@code sameLenAnno}, which describes the values before the assignment {@code
   * node}, without the expressions that might name the old value of {@code target}. For example,
   * after {@code m = x}, where {@code x} is {@code @SameLen("m[0]")}, the result does not contain
   * "m[0]", because after the assignment "m[0]" denotes an element of the new value of {@code m}.
   * The result contains {@code target} itself, which denotes the new value.
   *
   * @param sameLenAnno a {@code @SameLen} annotation that describes the values before {@code node}
   * @param target the variable that {@code node} assigns
   * @param value the right-hand side of {@code node}, or null if {@code node} does not assign a
   *     sequence expression to {@code target}, as in {@code b = new int[a.length]}
   * @param node an assignment
   * @return a copy of {@code sameLenAnno} without the expressions that might name the old value of
   *     {@code target}
   */
  private AnnotationMirror removeNamesOfOldValue(
      AnnotationMirror sameLenAnno,
      JavaExpression target,
      @Nullable JavaExpression value,
      AssignmentNode node) {
    if (value != null && value.syntacticEquals(target) && target.isDeterministic(atypeFactory)) {
      // A self-assignment such as `a = a` does not change the value of `a`.  A self-assignment to a
      // nondeterministic target, such as `choose().a = choose().a`, might.
      return sameLenAnno;
    }
    VariableElement variable =
        target instanceof LocalVariable localVariable
            ? localVariable.getElement()
            : target instanceof FieldAccess fieldAccess ? fieldAccess.getField() : null;
    if (variable == null) {
      // Only an assignment to a local variable or a field reassigns a variable.
      return sameLenAnno;
    }
    TreePath path = atypeFactory.getPath(node.getTree());
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    String targetString = target.toString();
    List<String> exprs =
        AnnotationUtils.getElementValueArray(
            sameLenAnno, atypeFactory.sameLenValueElement, String.class);
    List<String> result = new ArrayList<>(exprs.size());
    for (String expr : exprs) {
      if (expr.equals(targetString) || !dependentTypesHelper.mightName(expr, variable, path)) {
        result.add(expr);
      }
    }
    if (result.size() == exprs.size()) {
      return sameLenAnno;
    }
    // Removing elements preserves the alphabetical order that createSameLen requires.
    return atypeFactory.createSameLen(result);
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
   * <p>Omits a name that might name a variable that {@code firstOperand} or {@code secondOperand}
   * reassigns, such as "a" in the annotation {@code @SameLen("a")} of {@code b} in {@code b ==
   * choose(a = c, b)}: the annotation might have been computed before the reassignment, so the name
   * would describe the old value of the variable. See {@link #removeNamesOfReassignedVariables}.
   *
   * <p>Expressions that cannot appear in a {@code @SameLen} annotation, such as array creations,
   * are not checked, because {@link SameLenAnnotatedTypeFactory#createCombinedSameLen} does not add
   * them to the refined annotation.
   *
   * @param left the first argument to the equality operator, or the receiver of its length access
   * @param right the second argument to the equality operator, or the receiver of its length access
   * @param firstOperand the first argument to the equality operator, which is or contains {@code
   *     left}
   * @param secondOperand the second argument to the equality operator, which is or contains {@code
   *     right}
   * @param store the store in which to perform refinement
   */
  private void refineEq(
      Node left, Node right, Node firstOperand, Node secondOperand, CFStore store) {
    List<JavaExpression> exprs = new ArrayList<>(2);
    List<AnnotationMirror> annos = new ArrayList<>(2);
    for (Node internal : splitAssignments(left)) {
      exprs.add(JavaExpression.fromNode(internal));
      annos.add(getAnno(internal));
    }
    for (Node internal : splitAssignments(right)) {
      exprs.add(JavaExpression.fromNode(internal));
      annos.add(getAnno(internal));
    }

    AnnotationMirror combinedSameLen = atypeFactory.createCombinedSameLen(exprs, annos);
    combinedSameLen =
        removeNamesOfReassignedVariables(combinedSameLen, left, right, firstOperand, secondOperand);

    propagateCombinedSameLen(combinedSameLen, left, store);
  }

  /**
   * Returns a copy of {@code sameLenAnno} without the expressions that might name a variable that
   * the operands of an equality test reassign, except for those that name the value after the
   * reassignment.
   *
   * <p>The values and annotations of the operands might be computed before an assignment within an
   * operand. Examples are the annotation of the right operand {@code x} in {@code (m = x) == x},
   * and the left operand {@code m} in {@code m.length == (b = new int[(m = c).length - 1]).length}.
   * Afterward, an expression that names the variable would name its new value. An expression that
   * is the target of an assignment whose value is {@code left} or {@code right}, such as {@code m}
   * in {@code (m = x) == x}, names the value that is compared, so it is kept, unless something that
   * is evaluated afterward might reassign a variable that it names.
   *
   * @param sameLenAnno a {@code @SameLen} annotation that is computed from the operands
   * @param left the first argument to the equality operator, or the receiver of its length access
   * @param right the second argument to the equality operator, or the receiver of its length access
   * @param firstOperand the first argument to the equality operator, which is or contains {@code
   *     left}
   * @param secondOperand the second argument to the equality operator, which is or contains {@code
   *     right}
   * @return a copy of {@code sameLenAnno} without the expressions that might name the old value of
   *     a variable that the operands reassign
   */
  private AnnotationMirror removeNamesOfReassignedVariables(
      AnnotationMirror sameLenAnno, Node left, Node right, Node firstOperand, Node secondOperand) {
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    List<String> exprs =
        AnnotationUtils.getElementValueArray(
            sameLenAnno, atypeFactory.sameLenValueElement, String.class);
    List<String> result = new ArrayList<>(exprs.size());
    for (String expr : exprs) {
      // mightNameVariableAssignedIn examines the source code of the operands, so it also finds
      // assignments, such as those of postfix increments, that the control flow graph represents
      // outside an operand's transitive operands.
      if (!dependentTypesHelper.mightNameVariableAssignedIn(expr, firstOperand, secondOperand)
          || namesAssignedValue(expr, left, secondOperand)
          || namesAssignedValue(expr, right, null)) {
        result.add(expr);
      }
    }
    if (result.size() == exprs.size()) {
      return sameLenAnno;
    }
    // Removing elements preserves the alphabetical order that createSameLen requires.
    return atypeFactory.createSameLen(result);
  }

  /**
   * Returns true if {@code expr} names the value of {@code operand} after it is evaluated (and
   * after {@code later} is evaluated). That is the case if {@code expr} is the target of {@code
   * operand} when it is an assignment, or recursively of its right-hand side, as {@code m} and
   * {@code a} are in {@code a = m = x}.
   *
   * @param expr a Java expression
   * @param operand a node, possibly an assignment
   * @param later a node that is evaluated after {@code operand}, or null if none
   * @return true if {@code expr} names the value of {@code operand} after it is evaluated
   */
  private boolean namesAssignedValue(String expr, Node operand, @Nullable Node later) {
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    for (Node node = operand;
        node instanceof AssignmentNode assignment;
        node = assignment.getExpression()) {
      JavaExpression target = JavaExpression.fromNode(assignment.getTarget());
      if (expr.equals(target.toString())
          && target.isDeterministic(atypeFactory)
          // The target is evaluated before the right-hand side.  In `arr[k] = (k = 1)`, afterward
          // "arr[k]" does not name the element that was assigned.
          && !dependentTypesHelper.mightNameVariableAssignedIn(
              expr, assignment.getTarget(), assignment.getExpression())
          && (later == null || !dependentTypesHelper.mightNameVariableAssignedIn(expr, later))) {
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
