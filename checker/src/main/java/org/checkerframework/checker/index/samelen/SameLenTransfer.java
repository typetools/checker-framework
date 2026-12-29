package org.checkerframework.checker.index.samelen;

import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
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
import org.checkerframework.dataflow.cfg.node.ClassNameNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.SuperNode;
import org.checkerframework.dataflow.cfg.node.ThisNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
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
    // If true, then after the assignment the target denotes a different location than the one that
    // was assigned, as in `n.values = id(n = other, a)`.  The base transfer function has removed
    // the target from the store, and the combined @SameLen annotation must not mention it.
    boolean rhsMayRelocateTarget = rhsMayRelocateTarget(node);

    // targetRec is the receiver for the left-hand side of the assignment.
    JavaExpression targetRec = JavaExpression.fromNode(recNode);
    if (atypeFactory.getDependentTypesHelper().mightChangeSelector(targetRec, node)) {
      // Afterward, the target's text might denote a different variable than the one that was
      // assigned, so store no fact about it.  For example, in `rows[rows[0][0]] = b` and
      // `rows[index()] = b`, the index might read the assigned element.  But `cube[0][0] = b` does
      // not change which element its target denotes.  Also remove the value of the right-hand side,
      // which `super.visitAssignment` stored for the target.
      result.getRegularStore().clearValue(targetRec);
      return result;
    }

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
          if (rhsMayRelocateTarget) {
            combinedSameLen = removeFromSameLen(combinedSameLen, targetRec);
          }

          propagateCombinedSameLen(combinedSameLen, node, result.getRegularStore());
          return result;
        }
      }
    }

    AnnotationMirror rightAnno =
        atypeFactory.getAnnotatedType(exprNode.getTree()).getPrimaryAnnotationInHierarchy(UNKNOWN);

    // If the left side of the assignment is an array or a string, then have both the right and
    // left side be SameLen of each other.

    JavaExpression exprRec = JavaExpression.fromNode(exprNode);

    if (IndexUtil.isSequenceType(recNode.getType())
        || (rightAnno != null && atypeFactory.areSameByClass(rightAnno, SameLen.class))) {

      AnnotationMirror rightAnnoOrUnknown = rightAnno == null ? UNKNOWN : rightAnno;

      AnnotationMirror combinedSameLen =
          atypeFactory.createCombinedSameLen(
              Arrays.asList(targetRec, exprRec), Arrays.asList(UNKNOWN, rightAnnoOrUnknown));
      if (rhsMayRelocateTarget) {
        combinedSameLen = removeFromSameLen(combinedSameLen, targetRec);
      }

      propagateCombinedSameLen(combinedSameLen, node, result.getRegularStore());
    }

    return result;
  }

  /**
   * Returns a copy of the given {@code @SameLen} annotation that does not contain the given
   * expression.
   *
   * @param sameLenAnno a {@code @SameLen} annotation
   * @param expr an expression to remove from {@code sameLenAnno}
   * @return a copy of {@code sameLenAnno} that does not contain {@code expr}
   */
  private AnnotationMirror removeFromSameLen(AnnotationMirror sameLenAnno, JavaExpression expr) {
    List<String> values =
        new ArrayList<>(
            AnnotationUtils.getElementValueArray(
                sameLenAnno, atypeFactory.sameLenValueElement, String.class));
    if (!values.remove(expr.toString())) {
      return sameLenAnno;
    }
    // Removing an element preserves the alphabetical order that createSameLen requires.
    return atypeFactory.createSameLen(values);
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
      CFValue value, @Nullable VariableElement variable, @Nullable TreePath path) {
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
   * if its operand might change which element it denotes, as {@code k = 1} does in {@code (rows[k]
   * = ((k = 1) == 1 ? saved : saved)) == saved} (see {@link #mightChangeAssignedTarget}).
   * Expressions that cannot appear in a {@code @SameLen} annotation, such as array creations, are
   * not checked.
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
    addComparedOperand(left, firstOperand, secondOperand, exprs, annos);
    addComparedOperand(right, secondOperand, firstOperand, exprs, annos);

    AnnotationMirror combinedSameLen = atypeFactory.createCombinedSameLen(exprs, annos);

    propagateCombinedSameLen(combinedSameLen, left, store);
  }

  /**
   * Adds to {@code exprs} each deterministic expression that has the value of the given operand of
   * an equality comparison when the comparison completes (see {@link #nodesWithValueOf}) and that
   * still denotes the sequence that was compared, and adds to {@code annos} the annotation of the
   * operand itself and of each of its sides (see {@link #sidesOf}), without the names that might
   * change before the comparison completes (see {@link #annoWhenComparisonCompletes}) and without
   * the expressions that might name a variable that an operand reassigns or whose value a call in
   * an operand might change (see {@link #withoutExpressionsAssignedIn}). See {@link #refineEq}.
   *
   * <p>The annotation of a side describes the sequence that was compared even if the side's
   * expression no longer denotes that sequence. For example, after {@code a = new int[c.length]},
   * in {@code a.length == (b = pick(a = replacement)).length}, the left {@code a} is not a current
   * expression, because the right operand reassigns it, but its annotation {@code @SameLen("c")}
   * still shows that {@code b} has the same length as {@code c} if the comparison is true.
   *
   * <p>The annotation of the operand is used even if a later write changes the value of the
   * operand, so that {@link #nodesWithValueOf} omits it. For example, in {@code this.a.length == (c
   * = resetAndReturn(b)).length}, where {@code resetAndReturn} reassigns {@code this.a} and {@code
   * saved} has type {@code @SameLen("this.a")}, the expressions do not include {@code this.a}, but
   * {@code saved} has the length of the sequence that {@code this.a} referred to when it was
   * evaluated, so the annotations include {@code saved}.
   *
   * @param operand an argument to the equality operator, or its sequence (the receiver of a length
   *     access that is an argument)
   * @param ownOperand the operand of the equality operator that contains {@code operand}
   * @param otherOperand the other operand of the equality operator
   * @param exprs the list to which to add expressions
   * @param annos the list to which to add annotations
   */
  private void addComparedOperand(
      Node operand,
      Node ownOperand,
      Node otherOperand,
      List<JavaExpression> exprs,
      List<AnnotationMirror> annos) {
    for (Node internal : nodesWithValueOf(operand)) {
      JavaExpression expr = JavaExpression.fromNode(internal);
      // Examine the whole chain of assignments, not only the assignment to `internal`:  after an
      // inner assignment of a chain, the outer assignments write their targets, as `cube[0] = ...`
      // does after `cube[0][0] = x` in `cube[0] = cube[0][0] = x`.
      boolean stale =
          internal.isLValue()
              ? mightChangeAssignedTarget(expr, operand, otherOperand)
                  || mightNameVariableAssignedIn(expr, otherOperand)
              : mightNameVariableAssignedIn(expr, ownOperand, otherOperand);
      // A later evaluation of a nondeterministic expression, such as a call to a method that is not
      // @Deterministic, might yield a sequence of a different length than the one that was
      // compared.  So the expression must not appear in the @SameLen annotation of the other
      // expressions.
      if (expr.isDeterministic(atypeFactory) && !stale) {
        exprs.add(expr);
      }
    }
    List<Node> parts = sidesOf(operand);
    if (operand instanceof AssignmentNode) {
      // The sides of an assignment do not include the assignment itself.
      parts.add(operand);
    }
    for (Node part : parts) {
      AnnotationMirror anno = annoWhenComparisonCompletes(part);
      if (anno != null) {
        annos.add(
            withoutExpressionsAssignedIn(
                anno, expressionsRelatedByCall(part), ownOperand, otherOperand));
      }
    }
  }

  /**
   * Returns the expressions in the declared {@code @SameLen} return type of the method that {@code
   * node} calls, if they describe the state when the call completes. For example, if {@code
   * reset()} has the return type {@code @SameLen("this.slot")}, then its result has the length of
   * the {@code slot} that exists after the call, even if the call reassigns {@code slot}.
   *
   * <p>The result is empty if the call has arguments or if its receiver is not a local variable,
   * {@code this}, {@code super}, or a class name. Then viewpoint adaptation might replace a formal
   * parameter or {@code this} in the return type by an expression whose value an argument or the
   * call itself changes, so the adapted expression might not describe the result.
   *
   * @param node a node
   * @return the expressions that have the length of the result of the call {@code node} when the
   *     call completes, or an empty list if {@code node} is not a call or none are known
   */
  private List<String> expressionsRelatedByCall(Node node) {
    if (!(node instanceof MethodInvocationNode invocation)
        || !invocation.getArguments().isEmpty()) {
      return Collections.emptyList();
    }
    MethodInvocationTree invocationTree = invocation.getTree();
    if (invocationTree == null) {
      return Collections.emptyList();
    }
    Node receiver = invocation.getTarget().getReceiver();
    if (!(receiver instanceof LocalVariableNode
        || receiver instanceof ThisNode
        || receiver instanceof SuperNode
        || receiver instanceof ClassNameNode)) {
      return Collections.emptyList();
    }
    // Use the declared type, not the type of the call:  dataflow might have refined the latter by a
    // relation that held before the call.  A polymorphic return type is about the receiver before
    // the call.
    if (!atypeFactory
        .getAnnotatedType(invocation.getTarget().getMethod())
        .getReturnType()
        .hasPrimaryAnnotation(SameLen.class)) {
      return Collections.emptyList();
    }
    AnnotationMirror returnAnno =
        atypeFactory
            .methodFromUse(invocationTree)
            .executableType()
            .getReturnType()
            .getPrimaryAnnotation(SameLen.class);
    return returnAnno == null
        ? Collections.emptyList()
        : AnnotationUtils.getElementValueArray(
            returnAnno, atypeFactory.sameLenValueElement, String.class);
  }

  /**
   * Returns the sides of the given node: the targets of the assignments and the value-preserving
   * casts (see {@link #isValuePreservingCast}) in the chain of assignments and casts that starts
   * with it, and the operand of the last one; or just the node itself if it is neither an
   * assignment nor such a cast. For example, the sides of {@code a = (b = c)} are {@code a}, {@code
   * b}, and {@code c}, and the sides of {@code (String) (s = t)} are the cast, {@code s}, and
   * {@code t}. Each side evaluates to the value of {@code node}, though a side's expression might
   * denote a different value by the time an enclosing comparison completes (see {@link
   * #nodesWithValueOf}).
   *
   * @param node a node, possibly an assignment or a cast
   * @return the sides of {@code node}
   */
  private static List<Node> sidesOf(Node node) {
    List<Node> result = new ArrayList<>(2);
    Node current = node;
    while (true) {
      if (current instanceof AssignmentNode assignment) {
        result.add(assignment.getTarget());
        current = assignment.getExpression();
      } else if (current instanceof TypeCastNode cast && isValuePreservingCast(cast)) {
        result.add(cast);
        current = cast.getOperand();
      } else {
        break;
      }
    }
    result.add(current);
    return result;
  }

  /**
   * Returns {@code n}'s annotation from the SameLen hierarchy (see {@link #getAnno}), without the
   * expressions whose values might change after {@code n} is evaluated and before the comparison
   * that contains {@code n} completes (see {@link
   * #containsExpressionChangedBeforeComparisonCompletes}).
   *
   * <p>The annotation of {@code n} relates {@code n} to the values that the expressions in the
   * annotation had when {@code n} was evaluated. For example, in {@code b.length == (a =
   * c).length}, where {@code b} has type {@code @SameLen("a")}, the result for {@code b} does not
   * contain {@code a}, because after the comparison {@code a} refers to a different sequence. The
   * writes that are considered include those of an assignment whose right-hand side is {@code n},
   * as in {@code (a = b).length == c.length} where {@code b} has type {@code @SameLen("a")}.
   *
   * @param n a node in an operand of a comparison
   * @return {@code n}'s annotation from the SameLen hierarchy, without the expressions that might
   *     change before the comparison completes
   */
  private AnnotationMirror annoWhenComparisonCompletes(Node n) {
    AnnotationMirror anno = getAnno(n);
    if (anno == null || !atypeFactory.areSameByClass(anno, SameLen.class)) {
      return anno;
    }
    // Compute the writes once, and test each expression of `anno` against them.
    Predicate<AnnotationMirror> changed = annotationChangedBeforeComparisonCompletes(n);
    if (changed == null || !changed.test(anno)) {
      return anno;
    }
    List<String> unchanged = new ArrayList<>();
    List<String> values =
        AnnotationUtils.getElementValueArray(anno, atypeFactory.sameLenValueElement, String.class);
    for (String value : values) {
      if (!changed.test(atypeFactory.createSameLen(Collections.singletonList(value)))) {
        unchanged.add(value);
      }
    }
    // Removing elements preserves the alphabetical order that createSameLen requires.
    return unchanged.isEmpty() ? UNKNOWN : atypeFactory.createSameLen(unchanged);
  }

  /**
   * Returns {@code anno} without each expression that might name a variable that one of {@code
   * operands} assigns, or whose value a call in one of {@code operands} might change. Returns
   * {@code anno} itself if it is not a {@code @SameLen} annotation.
   *
   * @param anno an annotation from the SameLen hierarchy
   * @param relatedByCall expressions to keep even if a call in {@code operands} might change them,
   *     because {@code anno} relates them to the result of that call (see {@link
   *     #expressionsRelatedByCall}). The caller has already removed from {@code anno} each
   *     expression that code after that call might change.
   * @param operands the operands of an equality operator
   * @return {@code anno} without each expression whose value {@code operands} might change
   */
  private AnnotationMirror withoutExpressionsAssignedIn(
      AnnotationMirror anno, List<String> relatedByCall, Node... operands) {
    if (!atypeFactory.areSameByClass(anno, SameLen.class)) {
      return anno;
    }
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    List<String> expressions =
        AnnotationUtils.getElementValueArray(anno, atypeFactory.sameLenValueElement, String.class);
    List<String> kept = new ArrayList<>(expressions.size());
    for (String expr : expressions) {
      if (!dependentTypesHelper.mightNameVariableAssignedIn(expr, operands)
          && (relatedByCall.contains(expr) || !mightBeChangedByCallIn(expr, operands))) {
        kept.add(expr);
      }
    }
    if (kept.size() == expressions.size()) {
      return anno;
    }
    return kept.isEmpty() ? UNKNOWN : atypeFactory.createSameLen(kept);
  }

  /**
   * Returns true if a call in one of {@code operands} might change the value of {@code expression}.
   * For example, in {@code b.length == reset().length}, where {@code b} has the type
   * {@code @SameLen("this.slot")}, the call {@code reset()} might reassign the field {@code slot}
   * after {@code b} is evaluated.
   *
   * @param expression an expression from a {@code @SameLen} annotation
   * @param operands the operands of an equality operator
   * @return true if a call in one of {@code operands} might change the value of {@code expression}
   */
  private boolean mightBeChangedByCallIn(String expression, Node... operands) {
    Tree operandTree = operands[0].getTree();
    TreePath path = operandTree == null ? null : atypeFactory.getPath(operandTree);
    if (path == null) {
      // The expression cannot be parsed, so be conservative.
      return true;
    }
    JavaExpression expr;
    try {
      expr = atypeFactory.parseJavaExpressionString(expression, path);
    } catch (JavaExpressionParseException e) {
      // As in `propagateCombinedSameLen`, do not report the error here.  No type is refined for an
      // expression that cannot be parsed.
      return false;
    }
    return mightBeChangedByCallIn(expr, operands);
  }

  /**
   * Returns true if evaluating the operands of an equality operator might change which variable or
   * element the assignment target {@code target} denotes. Java evaluates the receiver of a field
   * access, or the array and index of an array access, before the assignment. For example, in
   * {@code (rows[k] = ((k = 1) == 1 ? saved : saved)) == saved}, the assignment writes {@code
   * rows[0]} if {@code k} is initially 0, but afterward {@code rows[k]} denotes {@code rows[1]}.
   * Likewise, in {@code (rows[rows[0].length] = incoming) == saved}, the assignment itself might
   * change the index, as it might in {@code (rows[index()] = incoming) == saved} if {@code index()}
   * reads the assigned element. But {@code (cube[0][0] = incoming) == saved} does not change which
   * element the target denotes. See {@link DependentTypesHelper#mightChangeSelector}. Returns false
   * if {@code target} cannot appear in a {@code @SameLen} annotation.
   *
   * @param target the Java expression for the target of an assignment
   * @param side the argument to the equality operator, or its sequence, that contains the
   *     assignment
   * @param otherOperand the other operand of the equality operator
   * @return true if evaluating the operands might change what {@code target} denotes
   */
  private boolean mightChangeAssignedTarget(JavaExpression target, Node side, Node otherOperand) {
    if (!SameLenAnnotatedTypeFactory.mayAppearInSameLen(target)) {
      return false;
    }
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    if (target instanceof LocalVariable
        || target instanceof FieldAccess
        || target instanceof ArrayAccess) {
      return dependentTypesHelper.mightChangeSelector(target, side, otherOperand);
    }
    return dependentTypesHelper.mightNameVariableAssignedIn(target.toString(), side);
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
