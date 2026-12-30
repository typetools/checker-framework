package org.checkerframework.checker.index.samelen;

import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
          combinedSameLen =
              removeNamesOfOldValue(combinedSameLen, targetRec, otherRec, lengthNode, node);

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
      combinedSameLen = removeNamesOfOldValue(combinedSameLen, targetRec, exprRec, exprNode, node);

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
   * Returns a copy of {@code sameLenAnno}, which describes the values before the assignment {@code
   * node}, without the expressions that might not denote the same sequences after the assignment.
   * For example, after {@code m = x}, where {@code x} is {@code @SameLen("m[0]")}, the result does
   * not contain "m[0]", because after the assignment "m[0]" denotes an element of the new value of
   * {@code m}. The expressions are:
   *
   * <ul>
   *   <li>{@code target}, which denotes the new value. It is removed only if it is not
   *       deterministic and side-effect-free (see {@link DependentTypesHelper#isPureThroughout}).
   *       The caller has already determined that {@code node} does not change which variable it
   *       denotes (see {@link DependentTypesHelper#mightChangeSelector}).
   *   <li>{@code source}, the sequence that the right-hand side is or whose length it uses. If it
   *       is a variable access, it is kept even if it names the variable that {@code node} assigns,
   *       if the assignment does not change which variable {@code source} denotes. For example,
   *       after {@code h1.arr = new int[h2.arr.length]}, {@code h2.arr} denotes either an unchanged
   *       array (if {@code h1} and {@code h2} differ) or the new array (if they are the same), and
   *       both have the same length as the new array. Any other {@code source}, such as a method
   *       call {@code choose(h.arr)}, is removed if it might name the variable that {@code node}
   *       assigns, because its value might depend on that variable.
   *   <li>Any other expression, such as one from an annotation. It is removed if it might name the
   *       variable that {@code node} assigns.
   * </ul>
   *
   * <p>Also removed is each expression other than {@code target} that might name a variable that
   * {@code rhs} reassigns: the expression was evaluated, or the annotation that contains it was
   * computed, before the reassignment. For example, in {@code out = new int[box.rows[(box =
   * other).index].length]} or {@code out = box.rows[(box = other).index]}, where {@code index} is a
   * static field, {@code rhs} reads {@code box.rows} before it reassigns {@code box}, but {@code
   * source} is "box.rows[Box.index]", because a Java expression omits the qualifier of a static
   * field.
   *
   * <p>A self-assignment such as {@code a = a} does not change the value of {@code a}, so it
   * removes no expression.
   *
   * @param sameLenAnno a {@code @SameLen} annotation that describes the values before {@code node}
   * @param target the left-hand side of {@code node}
   * @param source the right-hand side of {@code node}, or the receiver of the length access in its
   *     dimension, as {@code a} in {@code b = new int[a.length]}
   * @param rhs the right-hand side of {@code node}, or the dimension of the array creation that is
   *     the right-hand side of {@code node}
   * @param node an assignment
   * @return a copy of {@code sameLenAnno} without the expressions that might not denote the same
   *     sequences after {@code node}
   */
  private AnnotationMirror removeNamesOfOldValue(
      AnnotationMirror sameLenAnno,
      JavaExpression target,
      JavaExpression source,
      Node rhs,
      AssignmentNode node) {
    if (isSelfAssignment(target, node.getTarget(), node.getExpression())) {
      return sameLenAnno;
    }
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    Predicate<String> namesVariable = expr -> mightNameVariableAssignedBy(expr, node);
    Predicate<String> namesVariableAssignedInRhs =
        expr -> dependentTypesHelper.mightNameVariableAssignedIn(expr, rhs);
    String targetString = target.toString();
    String sourceString = source.toString();
    // Only a variable access keeps the length of the sequence that the assignment might replace.  A
    // method call, for example, might return a sequence of a different length when the assignment
    // changes its argument.
    boolean sourceIsVariableAccess =
        source instanceof LocalVariable
            || source instanceof FieldAccess
            || source instanceof ArrayAccess;
    boolean keepSource =
        dependentTypesHelper.isPureThroughout(source)
            && (sourceIsVariableAccess
                ? !IndexUtil.selectorMightName(source, namesVariable)
                : !namesVariable.test(sourceString))
            && !namesVariableAssignedInRhs.test(sourceString);
    List<String> exprs =
        AnnotationUtils.getElementValueArray(
            sameLenAnno, atypeFactory.sameLenValueElement, String.class);
    List<String> result = new ArrayList<>(exprs.size());
    for (String expr : exprs) {
      boolean keep;
      if (expr.equals(targetString)) {
        keep = dependentTypesHelper.isPureThroughout(target);
      } else if (keepSource && expr.equals(sourceString)) {
        keep = true;
      } else {
        keep = !namesVariable.test(expr) && !namesVariableAssignedInRhs.test(expr);
      }
      if (keep) {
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
    addComparedOperand(left, firstOperand, secondOperand, exprs, annos);
    addComparedOperand(right, secondOperand, firstOperand, exprs, annos);

    AnnotationMirror combinedSameLen = atypeFactory.createCombinedSameLen(exprs, annos);
    combinedSameLen =
        removeNamesOfReassignedVariables(combinedSameLen, left, right, firstOperand, secondOperand);

    propagateCombinedSameLen(combinedSameLen, left, store);
  }

  /**
   * Adds to {@code exprs} each deterministic expression that has the value of the given operand of
   * an equality comparison when the comparison completes (see {@link #nodesWithValueOf}), and adds
   * to {@code annos} the annotation of the operand itself and of each of its sides (see {@link
   * #sidesOf}), without the names that might change before the comparison completes (see {@link
   * #annoWhenComparisonCompletes}) and without the expressions that might name a variable that an
   * operand reassigns or whose value a call in an operand might change (see {@link
   * #withoutExpressionsAssignedIn}). The caller, {@link #refineEq}, removes each expression that no
   * longer denotes the sequence that was compared (see {@link #removeNamesOfReassignedVariables}).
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
      // A later evaluation of a nondeterministic expression, such as a call to a method that is not
      // @Deterministic, might yield a sequence of a different length than the one that was
      // compared.  So the expression must not appear in the @SameLen annotation of the other
      // expressions.
      if (expr.isDeterministic(atypeFactory)) {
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
   * Returns a copy of {@code sameLenAnno} without the expressions that might name a variable that
   * the operands of an equality test reassign, except for those that name the compared values after
   * the equality test (see {@link #namesOfComparedValue}).
   *
   * <p>The values and annotations of the operands might be computed before an assignment within an
   * operand. Examples are the annotation of the right operand {@code x} in {@code (m = x) == x},
   * and the left operand {@code m} in {@code m.length == (b = new int[(m = c).length - 1]).length}.
   * Afterward, an expression that names the variable would name its new value. An expression that
   * is the target of an assignment whose value is {@code left} or {@code right}, such as {@code m}
   * in {@code (m = x) == x}, names the value that is compared, so it is kept, unless something that
   * is evaluated afterward might change what it denotes. Likewise, an operand that is read after
   * every reassignment, such as {@code rows[k]} in {@code (b = pick(k = 1, a)).length ==
   * rows[k].length}, is kept.
   *
   * <p>{@link #strengthenAnnotationOfEqualTo} is called with the operands in both orders, so the
   * order of {@code firstOperand} and {@code secondOperand} is not necessarily the order in which
   * they are evaluated. This method determines that order from their trees (see {@link
   * IndexUtil#isEvaluatedBefore}); if it cannot, it assumes that each might be evaluated after the
   * other.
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
    // mightNameVariableAssignedIn examines the source code of the operands, so it also finds
    // assignments, such as those of postfix increments, that the control flow graph represents
    // outside an operand's transitive operands.
    List<String> namesReassigned = new ArrayList<>();
    for (String expr : exprs) {
      if (dependentTypesHelper.mightNameVariableAssignedIn(expr, firstOperand, secondOperand)) {
        namesReassigned.add(expr);
      }
    }
    if (namesReassigned.isEmpty()) {
      return sameLenAnno;
    }
    List<Node> afterFirst =
        IndexUtil.isEvaluatedBefore(secondOperand, firstOperand, atypeFactory)
            ? Collections.emptyList()
            : Collections.singletonList(secondOperand);
    List<Node> afterSecond =
        IndexUtil.isEvaluatedBefore(firstOperand, secondOperand, atypeFactory)
            ? Collections.emptyList()
            : Collections.singletonList(firstOperand);
    Set<String> namesOfComparedValues = namesOfComparedValue(left, firstOperand, afterFirst);
    namesOfComparedValues.addAll(namesOfComparedValue(right, secondOperand, afterSecond));
    List<String> result = new ArrayList<>(exprs.size());
    for (String expr : exprs) {
      if (!namesReassigned.contains(expr) || namesOfComparedValues.contains(expr)) {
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
   * Returns the expressions that, after the equality test that {@code operand} is an operand of has
   * been evaluated, name the value of {@code value}. {@code value} is {@code operand} or the
   * receiver of its length access. The candidates are the targets of {@code value} if it is an
   * assignment, recursively of its right-hand side, and the innermost right-hand side, as {@code
   * a}, {@code m}, and {@code x} are in {@code a = m = x}. Looks through value-preserving casts (see
   * {@link #isValuePreservingCast}), as {@link #sidesOf} does.
   *
   * <p>A candidate does not name the value if it is not deterministic and side-effect-free (see
   * {@link DependentTypesHelper#isPureThroughout}), or if something that is evaluated after the
   * candidate might change what it denotes:
   *
   * <ul>
   *   <li>the candidate itself, unless it is an assignment target that denotes a fixed variable
   *       (see {@link IndexUtil#denotesFixedVariable});
   *   <li>for an assignment target, the right-hand side of the assignment, if it might reassign a
   *       variable that selects which variable the target denotes, as {@code k = 1} does in {@code
   *       arr[k] = (k = 1)}. A write to the target itself, as {@code a = other} in {@code a =
   *       pick(a = other, x)}, does not matter, because the assignment writes the target after
   *       evaluating its right-hand side;
   *   <li>for an assignment target, the assignment itself, if it might change which variable the
   *       target denotes, as {@code boxes[holder.arr.length].arr = x} might if {@code holder} is
   *       {@code boxes[0]}, and as {@code rows[rows[0].length] = x} and {@code rows[index()] = x}
   *       might (see {@link DependentTypesHelper#mightChangeSelector});
   *   <li>the enclosing assignments, which are evaluated after their right-hand sides, as the write
   *       to {@code h.arr} in {@code h.arr = (h.arr[0].arr = x)} changes what {@code h.arr[0].arr}
   *       denotes;
   *   <li>the arguments of the length method, if {@code value} is its receiver, as {@code m =
   *       other} in {@code (m = x).size(m = other)}; and
   *   <li>{@code later}.
   * </ul>
   *
   * @param value {@code operand} or the receiver of its length access; possibly an assignment or a
   *     cast
   * @param operand an operand of an equality test
   * @param later the nodes that are evaluated after {@code operand}
   * @return the expressions that, after the equality test has been evaluated, name the value of
   *     {@code value}
   */
  private Set<String> namesOfComparedValue(Node value, Node operand, List<Node> later) {
    List<Node> laterNodes = new ArrayList<>(later);
    @SuppressWarnings("interning:not.interned") // `value` is either `operand` itself or within it
    boolean isLengthReceiver = value != operand;
    if (isLengthReceiver && operand instanceof MethodInvocationNode invocation) {
      // The arguments of a length method are evaluated after its receiver.
      laterNodes.addAll(invocation.getArguments());
    }
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    Set<String> result = new HashSet<>();
    // The assignments whose right-hand side is, or contains, `node`.
    List<AssignmentNode> enclosing = new ArrayList<>();
    Node node = value;
    while (true) {
      if (node instanceof TypeCastNode cast && isValuePreservingCast(cast)) {
        node = cast.getOperand();
        continue;
      }
      if (!(node instanceof AssignmentNode assignment)) {
        break;
      }
      JavaExpression target = JavaExpression.fromNode(assignment.getTarget());
      boolean targetNamesValue;
      if (IndexUtil.denotesFixedVariable(target)) {
        // The assignment writes `target` after evaluating its right-hand side, so a write to
        // `target` within the right-hand side does not change what `target` denotes afterward, as
        // in `(a = pickSecond((a = other).length, x)) == b`.
        targetNamesValue = namesValueAfterward(target, laterNodes, enclosing);
      } else {
        targetNamesValue =
            namesValueAfterward(target, laterNodes, enclosing, assignment.getTarget())
                && !dependentTypesHelper.mightChangeSelector(target, assignment);
      }
      if (targetNamesValue) {
        result.add(target.toString());
      }
      enclosing.add(assignment);
      node = assignment.getExpression();
    }
    JavaExpression innermost = JavaExpression.fromNode(node);
    if (namesValueAfterward(innermost, laterNodes, enclosing, node)) {
      result.add(innermost.toString());
    }
    return result;
  }

  /**
   * Returns true if {@code candidate} is deterministic and side-effect-free, and nothing that is
   * evaluated after it might change what it denotes. See {@link #namesOfComparedValue}.
   *
   * @param candidate a Java expression
   * @param laterNodes nodes that are evaluated after {@code candidate}
   * @param enclosing assignments that are evaluated after {@code candidate}, whose right-hand sides
   *     are to be ignored
   * @param ownNodes the nodes whose evaluation might be interleaved with the evaluation of {@code
   *     candidate}, such as {@code candidate} itself
   * @return true if {@code candidate} denotes the same value after {@code laterNodes}, {@code
   *     enclosing}, and {@code ownNodes} are evaluated
   */
  private boolean namesValueAfterward(
      JavaExpression candidate,
      List<Node> laterNodes,
      List<AssignmentNode> enclosing,
      Node... ownNodes) {
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    if (!dependentTypesHelper.isPureThroughout(candidate)) {
      return false;
    }
    String candidateString = candidate.toString();
    List<Node> writers = new ArrayList<>(laterNodes);
    writers.addAll(Arrays.asList(ownNodes));
    return !dependentTypesHelper.mightNameVariableAssignedIn(
            candidateString, writers.toArray(new Node[0]))
        && !mightNameVariableAssignedBy(candidateString, enclosing);
  }

  /**
   * Returns true if {@code expr} might name the variable that one of {@code assignments} assigns.
   * Ignores the assignments within the right-hand sides of {@code assignments}.
   *
   * @param expr a Java expression
   * @param assignments assignments
   * @return true if {@code expr} might name the variable that one of {@code assignments} assigns
   */
  private boolean mightNameVariableAssignedBy(String expr, List<AssignmentNode> assignments) {
    for (AssignmentNode assignment : assignments) {
      if (mightNameVariableAssignedBy(expr, assignment)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if {@code expr} might name the variable or array element that {@code assignment}
   * assigns. Ignores the assignments within the right-hand side of {@code assignment}.
   *
   * @param expr a Java expression
   * @param assignment an assignment
   * @return true if {@code expr} might name the variable or array element that {@code assignment}
   *     assigns
   */
  private boolean mightNameVariableAssignedBy(String expr, AssignmentNode assignment) {
    JavaExpression target = JavaExpression.fromNode(assignment.getTarget());
    if (!(target instanceof LocalVariable
        || target instanceof FieldAccess
        || target instanceof ArrayAccess)) {
      return false;
    }
    Tree targetTree = assignment.getTarget().getTree();
    TreePath targetPath = targetTree == null ? null : atypeFactory.getPath(targetTree);
    // The assigned variable is null for an array element.
    return atypeFactory
        .getDependentTypesHelper()
        .mightName(expr, IndexUtil.assignedVariable(target), targetPath);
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
