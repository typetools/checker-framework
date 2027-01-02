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
import org.checkerframework.dataflow.cfg.node.CaseNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.framework.flow.CFAbstractStore;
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

  /**
   * Returns {@code value} with each expression that might name {@code variable} removed from its
   * {@code @SameLen} annotation. The remaining sequences still have the same length as one another,
   * because the assignment changes none of them. For example, after {@code a = c}, a value
   * {@code @SameLen({"a", "b", "d"})} becomes {@code @SameLen({"b", "d"})}. If no expressions
   * remain, the result is {@code @SameLenUnknown}. A single remaining expression is kept, because
   * it might name a sequence other than the one whose value this is (this method does not know
   * which expression the value belongs to).
   */
  @Override
  protected @Nullable CFValue valueNotNaming(
      CFValue value, VariableElement variable, @Nullable TreePath path) {
    AnnotationMirror anno =
        atypeFactory
            .getQualifierHierarchy()
            .findAnnotationInHierarchy(value.getAnnotations(), UNKNOWN);
    if (anno == null || !atypeFactory.areSameByClass(anno, SameLen.class)) {
      return null;
    }
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    List<String> kept = new ArrayList<>();
    for (String expression :
        AnnotationUtils.getElementValueArray(
            anno, atypeFactory.sameLenValueElement, String.class)) {
      if (!dependentTypesHelper.mightName(expression, variable, path)) {
        kept.add(expression);
      }
    }
    AnnotationMirror result = kept.isEmpty() ? UNKNOWN : atypeFactory.createSameLen(kept);
    return analysis.createSingleAnnotationValue(result, value.getUnderlyingType());
  }

  /**
   * Returns true if {@code node} is of the form "someArray.length".
   *
   * @param node a node
   * @return true if {@code node} is of the form "someArray.length"
   */
  private boolean isArrayLengthAccess(Node node) {
    return (node instanceof FieldAccessNode fan
        && fan.getFieldName().equals("length")
        && fan.getReceiver().getType().getKind() == TypeKind.ARRAY);
  }

  /**
   * Handles refinement of equality comparisons. Assumes "a == b" or "a.length == b.length"
   * evaluates to true. The method gives a and b SameLen of each other in the store.
   *
   * <p>Omits each expression in an annotation of {@code left} or {@code right} that might name a
   * variable that {@code firstOperand} or {@code secondOperand} reassigns, as {@code "a"} in
   * {@code @SameLen("a")} does in {@code b == choose(a = c, b)}: the annotation might have been
   * computed before the reassignment, so the expression would describe the old value of the
   * variable. The annotation's other expressions are kept, as are the facts about expressions that
   * remain current. For example, in {@code b == (a = c)}, where {@code b} has the type
   * {@code @SameLen("a")}, the refinement gives {@code b} and {@code c} the same length, but not
   * the old value of {@code a}.
   *
   * <p>Likewise, omits an expression of {@code left} or {@code right} that might name a variable
   * that either operand reassigns, as {@code rows[k]} does in {@code rows[k] == (b = rows[k = m])}
   * and {@code holder.rows[0]} does in {@code holder.rows[(holder = other).zero()].length ==
   * b.length}: if the expression was evaluated before the reassignment, then afterward it denotes a
   * different sequence than the one that was compared. This check is conservative: it also omits an
   * expression that was evaluated after the reassignment, because the order of evaluation is not
   * known. An assignment target is not omitted merely because its own operand assigns it, as {@code
   * a} in {@code (a = saved) == b}, whose new value is the one that was compared; but it is omitted
   * if its operand might reassign a variable that determines which element it denotes, as {@code k}
   * does in {@code (rows[k] = ((k = 1) == 1 ? saved : saved)) == saved} (see {@link
   * #mightChangeAssignedTarget}). Expressions that cannot appear in a {@code @SameLen} annotation,
   * such as array creations, are not checked.
   *
   * @param left the first argument to the equality operator, or its sequence
   * @param right the second argument to the equality operator, or its sequence
   * @param firstOperand the first operand of the equality operator
   * @param secondOperand the second operand of the equality operator
   * @param store the store in which to perform refinement
   */
  private void refineEq(
      Node left, Node right, Node firstOperand, Node secondOperand, CFStore store) {
    List<JavaExpression> exprs = new ArrayList<>(2);
    List<AnnotationMirror> annos = new ArrayList<>(2);
    addCurrentExpressions(left, firstOperand, secondOperand, exprs, annos);
    addCurrentExpressions(right, secondOperand, firstOperand, exprs, annos);

    AnnotationMirror combinedSameLen = atypeFactory.createCombinedSameLen(exprs, annos);

    propagateCombinedSameLen(combinedSameLen, left, store);
  }

  /**
   * Adds to {@code exprs} the Java expression of each part of {@code side} (see {@link
   * #splitAssignments}) that still denotes the sequence that was compared, and adds to {@code
   * annos} the SameLen annotation of each part, without the expressions that might name a variable
   * that an operand reassigns. See {@link #refineEq}.
   *
   * @param side an argument to the equality operator, or its sequence
   * @param ownOperand the operand of the equality operator that contains {@code side}
   * @param otherOperand the other operand of the equality operator
   * @param exprs a list to which to add Java expressions
   * @param annos a list to which to add SameLen annotations
   */
  private void addCurrentExpressions(
      Node side,
      Node ownOperand,
      Node otherOperand,
      List<JavaExpression> exprs,
      List<AnnotationMirror> annos) {
    for (Node internal : splitAssignments(side)) {
      JavaExpression expr = JavaExpression.fromNode(internal);
      boolean stale =
          internal.isLValue()
              ? mightChangeAssignedTarget(expr, ownOperand)
                  || mightNameVariableAssignedIn(expr, otherOperand)
              : mightNameVariableAssignedIn(expr, ownOperand, otherOperand);
      if (!stale) {
        exprs.add(expr);
      }
      annos.add(withoutExpressionsAssignedIn(getAnno(internal), ownOperand, otherOperand));
    }
  }

  /**
   * Returns {@code anno} without each expression that might name a variable that one of {@code
   * operands} assigns. Returns {@code anno} itself if it is not a {@code @SameLen} annotation.
   *
   * @param anno an annotation from the SameLen hierarchy
   * @param operands the operands of an equality operator
   * @return {@code anno} without each expression that might name a variable that one of {@code
   *     operands} assigns
   */
  private AnnotationMirror withoutExpressionsAssignedIn(AnnotationMirror anno, Node... operands) {
    if (!atypeFactory.areSameByClass(anno, SameLen.class)) {
      return anno;
    }
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    if (!dependentTypesHelper.mightNameVariableAssignedIn(
        Collections.singletonList(anno), operands)) {
      return anno;
    }
    List<String> kept = new ArrayList<>();
    for (String expr :
        AnnotationUtils.getElementValueArray(
            anno, atypeFactory.sameLenValueElement, String.class)) {
      if (!dependentTypesHelper.mightNameVariableAssignedIn(expr, operands)) {
        kept.add(expr);
      }
    }
    return kept.isEmpty() ? UNKNOWN : atypeFactory.createSameLen(kept);
  }

  /**
   * Returns true if {@code operand} might assign a variable that determines which variable or
   * element the assignment target {@code target} denotes: the receiver of a field access, or the
   * array or index of an array access. Java evaluates those before the right-hand side of the
   * assignment, so if the right-hand side reassigns one of them, then afterward {@code target}
   * denotes a different variable or element than the one that was assigned. For example, in {@code
   * (rows[k] = ((k = 1) == 1 ? saved : saved)) == saved}, the assignment writes {@code rows[0]} if
   * {@code k} is initially 0, but afterward {@code rows[k]} denotes {@code rows[1]}. An assignment
   * to a local variable, as in {@code (a = saved) == b}, has no such parts. Returns false if {@code
   * target} cannot appear in a {@code @SameLen} annotation.
   *
   * @param target the Java expression for the target of an assignment within {@code operand}
   * @param operand an operand of an equality operator
   * @return true if {@code operand} might reassign a variable that determines what {@code target}
   *     denotes
   */
  private boolean mightChangeAssignedTarget(JavaExpression target, Node operand) {
    if (target instanceof LocalVariable
        || !SameLenAnnotatedTypeFactory.mayAppearInSameLen(target)) {
      return false;
    }
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    if (target instanceof FieldAccess fieldAccess) {
      return dependentTypesHelper.mightNameVariableAssignedIn(
          fieldAccess.getReceiver().toString(), operand);
    } else if (target instanceof ArrayAccess arrayAccess) {
      // Examine the array and the index, not the element:  the assignment to the element itself,
      // within `operand`, does not change which element `target` denotes.
      return dependentTypesHelper.mightNameVariableAssignedIn(
              arrayAccess.getArray().toString(), operand)
          || dependentTypesHelper.mightNameVariableAssignedIn(
              arrayAccess.getIndex().toString(), operand);
    } else {
      return dependentTypesHelper.mightNameVariableAssignedIn(target.toString(), operand);
    }
  }

  /**
   * Returns true if {@code expr} can appear in a {@code @SameLen} annotation and might name a
   * variable that one of {@code operands} assigns. An expression that cannot appear in a {@code
   * SameLen} annotation, such as an array creation, is ignored, because {@link
   * SameLenAnnotatedTypeFactory#createCombinedSameLen} does not add it to the refined annotation.
   *
   * @param expr a Java expression
   * @param operands operands of an equality operator
   * @return true if {@code expr} can appear in a {@code @SameLen} annotation and might name a
   *     variable that one of {@code operands} assigns
   */
  private boolean mightNameVariableAssignedIn(JavaExpression expr, Node... operands) {
    return SameLenAnnotatedTypeFactory.mayAppearInSameLen(expr)
        && atypeFactory
            .getDependentTypesHelper()
            .mightNameVariableAssignedIn(expr.toString(), operands);
  }

  /**
   * Returns {@code n}'s annotation from the SameLen hierarchy, or {@code @SameLenUnknown} if {@code
   * n} has none. For example, an expression whose type is a type variable might have no primary
   * annotation.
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
   * @return {@code n}'s annotation from the SameLen hierarchy, or {@code @SameLenUnknown}
   */
  AnnotationMirror getAnno(Node n) {
    AnnotationMirror anno;
    if (n.isLValue()) {
      assert n.getTree() != null : "@AssumeAssertion(nullness): an lvalue has a tree";
      anno = atypeFactory.getAnnotatedType(n.getTree()).getPrimaryAnnotationInHierarchy(UNKNOWN);
    } else {
      CFValue cfValue = analysis.getValue(n);
      anno =
          cfValue == null
              ? null
              : atypeFactory
                  .getQualifierHierarchy()
                  .findAnnotationInHierarchy(cfValue.getAnnotations(), UNKNOWN);
    }
    return anno == null ? UNKNOWN : anno;
  }

  /** Implements the transfer rules for both equal nodes and not-equals nodes. */
  @Override
  protected TransferResult<CFValue, CFStore> strengthenAnnotationOfEqualTo(
      TransferResult<CFValue, CFStore> result,
      Node firstNode,
      Node secondNode,
      @Nullable CFValue firstValue,
      @Nullable CFValue secondValue,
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

  /**
   * {@inheritDoc}
   *
   * <p>Furthermore, if the superclass refines the parts of the switch selector expression
   * separately, this method gives them the same length as one another. For example, in {@code
   * switch (x = (this.field = stable))}, a guard might have reassigned {@code this.field}, but
   * {@code x} and {@code stable} both still hold the value that the switch tests.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitCase(
      CaseNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitCase(n, in);
    if (!IndexUtil.isSequenceType(n.getSwitchOperand().getExpression().getType())) {
      return result;
    }
    List<Node> selectorParts = getSelectorPartsToRefine(n);
    if (selectorParts.size() < 2) {
      // `strengthenAnnotationOfEqualTo` has already related all the parts of a single node.
      return result;
    }
    Node firstPart = selectorParts.get(0);
    TreePath path = atypeFactory.getPath(firstPart.getTree());
    if (path == null) {
      return result;
    }

    CFStore inStore = in.getThenStore();
    CFStore thenStore = result.getThenStore();
    List<JavaExpression> exprs = new ArrayList<>();
    List<AnnotationMirror> annos = new ArrayList<>();
    for (Node selectorPart : selectorParts) {
      for (Node internal : splitAssignments(selectorPart)) {
        JavaExpression expr = JavaExpression.fromNode(internal);
        if (!SameLenAnnotatedTypeFactory.mayAppearInSameLen(expr)
            || !CFAbstractStore.canInsertJavaExpression(expr)) {
          continue;
        }
        exprs.add(expr);
        // Also use the value from before this case, because refining a part on its own discards
        // what was known about the part.
        annos.add(withoutAssignableExpressions(inStore.getValue(expr), path));
        annos.add(withoutAssignableExpressions(thenStore.getValue(expr), path));
      }
    }
    if (exprs.size() >= 2) {
      propagateCombinedSameLen(
          atypeFactory.createCombinedSameLen(exprs, annos), firstPart, thenStore);
    }
    return result;
  }

  /**
   * Returns the SameLen annotation of {@code value}, without each expression whose value other
   * code, such as a method that the guard of a case calls, might have changed. The store does not
   * discard such an expression from the annotation of a local variable when a method is called.
   *
   * @param value an abstract value, or null
   * @param path the location at which to parse the expressions in the annotation
   * @return the SameLen annotation of {@code value}, without each expression whose value other code
   *     might have changed; {@code @SameLenUnknown} if none remain
   */
  private AnnotationMirror withoutAssignableExpressions(@Nullable CFValue value, TreePath path) {
    AnnotationMirror anno =
        value == null
            ? null
            : atypeFactory
                .getQualifierHierarchy()
                .findAnnotationInHierarchy(value.getAnnotations(), UNKNOWN);
    if (anno == null || !atypeFactory.areSameByClass(anno, SameLen.class)) {
      return UNKNOWN;
    }
    List<String> kept = new ArrayList<>();
    for (String exprString :
        AnnotationUtils.getElementValueArray(
            anno, atypeFactory.sameLenValueElement, String.class)) {
      try {
        JavaExpression expr = atypeFactory.parseJavaExpressionString(exprString, path);
        if (!expr.isAssignableByOtherCode() && !expr.containsOfClass(MethodCall.class)) {
          kept.add(exprString);
        }
      } catch (JavaExpressionParseException e) {
        // Omitting the expression only loses precision.
      }
    }
    return kept.isEmpty() ? UNKNOWN : atypeFactory.createSameLen(kept);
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
