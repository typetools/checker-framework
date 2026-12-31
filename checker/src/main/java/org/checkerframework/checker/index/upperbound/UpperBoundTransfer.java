package org.checkerframework.checker.index.upperbound;

import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.index.IndexAbstractTransfer;
import org.checkerframework.checker.index.IndexRefinementInfo;
import org.checkerframework.checker.index.IndexUtil;
import org.checkerframework.checker.index.Subsequence;
import org.checkerframework.checker.index.inequality.LessThanAnnotatedTypeFactory;
import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.checker.index.qual.SubstringIndexFor;
import org.checkerframework.checker.index.upperbound.UBQualifier.LessThanLengthOf;
import org.checkerframework.checker.index.upperbound.UBQualifier.UpperBoundUnknownQualifier;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.value.ValueAnnotatedTypeFactory;
import org.checkerframework.common.value.ValueCheckerUtils;
import org.checkerframework.common.value.qual.StaticallyExecutable;
import org.checkerframework.dataflow.analysis.RegularTransferResult;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.ArrayCreationNode;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.CaseNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.IntegerLiteralNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.NarrowingConversionNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NumericalAdditionNode;
import org.checkerframework.dataflow.cfg.node.NumericalMultiplicationNode;
import org.checkerframework.dataflow.cfg.node.NumericalSubtractionNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.util.NodeUtils;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.TreeUtils;

/**
 * Contains the transfer functions for the upper bound type system, a part of the Index Checker.
 * This class implements the following refinement rules:
 *
 * <ul>
 *   <li>1. Refine the type of expressions used as an array dimension to be less than the length of
 *       the array to which the new array is assigned. For example, in {@code int[] array = new
 *       int[expr];}, the type of expr is {@code @LTEqLengthOf("array")}.
 *   <li>2. If {@code other * node} has type {@code typeOfMultiplication}, then if {@code other} is
 *       positive, then {@code node} is {@code typeOfMultiplication}.
 *   <li>3. If {@code other * node} has type {@code typeOfMultiplication}, if {@code other} is
 *       greater than 1, then {@code node} is {@code typeOfMultiplication} plus 1.
 *   <li>4. Given a subtraction node, {@code node}, that is known to have type {@code
 *       typeOfSubtraction}. An offset can be applied to the left node (i.e., the left node has the
 *       same type, but with an offset based on the right node).
 *   <li>5. In an addition expression, refine the two operands based on the type of the whole
 *       expression with appropriate offsets.
 *   <li>6. If an addition expression has a type that is less than the length of an array, and one
 *       of the operands is non-negative, then the other is less than or equal to the length of the
 *       array.
 *   <li>7. If an addition expression has a type that is less than the length of an array, and one
 *       of the operands is positive, then the other is also less than the length of the array.
 *   <li>8. if x &lt; y, and y has a type that is related to the length of an array, then x has the
 *       same type, with an offset that is one less.
 *   <li>9. if x &le; y, and y has a type that is related to the length of an array, then x has the
 *       same type.
 *   <li>10. refine the subtrahend in a subtraction which is greater than or equal to a certain
 *       offset. The type of the subtrahend is refined to the type of the minuend with the offset
 *       added.
 *   <li>11. if two variables are equal, they have the same type
 *   <li>12. If one node in a != expression is a sequence length field or method access (optionally
 *       with a constant offset subtracted) and the other node is less than or equal to that
 *       sequence length (minus the offset), then refine the other node's type to less than the
 *       sequence length (minus the offset).
 *   <li>13. If some Node a is known to be less than the length of some array, x, then the type of a
 *       + b is {@code @LTLengthOf(value="x", offset="-b")}. If b is known to be less than the
 *       length of some other array, y, then the type of a + b is {@code @LTLengthOf(value={"x",
 *       "y"}, offset={"-b", "-a"})}.
 *   <li>14. If a is known to be less than the length of x when some offset, o, is added to a (the
 *       type of a is {@code @LTLengthOf(value="x", offset="o"))}, then the type of a + b is
 *       {@code @LTLengthOf(value="x",offset="o - b")}. (Note, if "o - b" can be computed, then it
 *       is and the result is used in the annotation.)
 *   <li>15. If expression i has type {@code @LTLengthOf(value = "f2", offset = "f1.length")} int
 *       and expression j is less than or equal to the length of f1, then the type of i + j is
 *       {@code @LTLengthOf("f2")}.
 *   <li>16. If some Node a is known to be less than the length of some sequence x, then the type of
 *       a - b is {@code @LTLengthOf(value="x", offset="b")}.
 *   <li>17. If some Node a is known to be less than the length of some sequence x, and if b is
 *       non-negative or positive, then a - b should keep the types of a.
 *   <li>18. The type of a sequence length access (i.e., array.length) is
 *       {@code @LTLengthOf(value={"array"...}, offset="-1")} where "array"... is the set of all
 *       sequences that are the same length (via the SameLen checker) as "array"
 *   <li>19. If n is an array length field access, then the type of a.length combines
 *       {@code @LTEqLengthOf("a")} and the value of a.length in the store.
 *   <li>20. If n is a String.length() method invocation, then the type of s.length() combines
 *       {@code @LTEqLengthOf("s")} and the value of s.length() in the store.
 * </ul>
 */
public class UpperBoundTransfer extends IndexAbstractTransfer {

  /** The type factory associated with this transfer function. */
  private final UpperBoundAnnotatedTypeFactory atypeFactory;

  /** The int TypeMirror. */
  private final TypeMirror intTM;

  /** String.startsWith(String) method. */
  private final ExecutableElement startsWithMethod;

  /** String.endsWith(String) method. */
  private final ExecutableElement endsWithMethod;

  /** String.length() method. */
  private final ExecutableElement stringLengthMethod;

  /**
   * Creates a new UpperBoundTransfer.
   *
   * @param analysis the analysis for this transfer function
   */
  public UpperBoundTransfer(UpperBoundAnalysis analysis) {
    super(analysis);
    atypeFactory = (UpperBoundAnnotatedTypeFactory) analysis.getTypeFactory();
    intTM = atypeFactory.types.getPrimitiveType(TypeKind.INT);

    startsWithMethod =
        TreeUtils.getMethod("java.lang.String", "startsWith", 1, atypeFactory.getProcessingEnv());
    endsWithMethod =
        TreeUtils.getMethod("java.lang.String", "endsWith", 1, atypeFactory.getProcessingEnv());
    stringLengthMethod =
        TreeUtils.getMethod("java.lang.String", "length", 0, atypeFactory.getProcessingEnv());
  }

  /**
   * Case 1: Refine the type of expressions used as an array dimension to be less than the length of
   * the array to which the new array is assigned. For example, in "int[] array = new int[expr];",
   * the type of expr is @LTEqLengthOf("array").
   */
  @Override
  public TransferResult<CFValue, CFStore> visitAssignment(
      AssignmentNode node, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitAssignment(node, in);

    Node expNode = node.getExpression();

    // strip off typecast if any
    Node expNodeSansCast = (expNode instanceof TypeCastNode tcn) ? tcn.getOperand() : expNode;
    // null if right-hand-side is not an array creation expression
    ArrayCreationNode acNode = (expNodeSansCast instanceof ArrayCreationNode acn2) ? acn2 : null;

    if (acNode != null) {
      // Right-hand side of assignment is an array creation expression
      List<Node> nodeList = acNode.getDimensions();
      // The tree is null only for a varargs array, which is not the right-hand side of an
      // assignment.
      if (nodeList.isEmpty() || !(acNode.getTree() instanceof NewArrayTree newArrayTree)) {
        return result;
      }
      Node dim = acNode.getDimension(0);
      JavaExpression arrayExpr = JavaExpression.fromNode(node.getTarget());
      Predicate<String> namesTarget = mightNameAssignedVariable(arrayExpr, node.getTarget());
      Node[] dims = nodeList.toArray(new Node[0]);
      Node[] laterDims = nodeList.subList(1, nodeList.size()).toArray(new Node[0]);
      // True of each expression that might name a variable that a dimension assigns.  The
      // assignments in the dimensions are collected once, rather than once per expression.
      Predicate<String> namesAssignedInDims = mightNameVariableAssignedIn(dims);
      Predicate<String> namesAssignedInLaterDims = mightNameVariableAssignedIn(laterDims);
      // A dimension that assigns an array element, as `(rows[0] = larger)` does in
      // `new int[rows[0].length][(rows[0] = larger).length]`, or that calls a method that is not
      // side-effect-free, might change the value of each expression that reads the heap.
      Tree targetTree = node.getTarget().getTree();
      TreePath targetPath = targetTree == null ? null : atypeFactory.getPath(targetTree);
      Predicate<String> readsHeap = expression -> mightReadHeap(expression, targetPath);
      // Use the source code of the dimensions, not the trees of their nodes, because the node for a
      // postfix increment such as `sizes[0]++` is a use of a synthetic variable.
      List<? extends ExpressionTree> dimTrees = newArrayTree.getDimensions();
      if (mightWriteHeap(dimTrees)) {
        namesAssignedInDims = namesAssignedInDims.or(readsHeap);
      }
      if (mightWriteHeap(dimTrees.subList(1, dimTrees.size()))) {
        namesAssignedInLaterDims = namesAssignedInLaterDims.or(readsHeap);
      }
      // Effectively final, so that a lambda expression can use it.
      Predicate<String> laterDimsMightChange = namesAssignedInLaterDims;
      DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
      if (arrayExpr instanceof ArrayAccess
          && DependentTypesHelper.selectors(arrayExpr).stream()
              .anyMatch(selector -> dependentTypesHelper.mightRead(selector, arrayExpr))) {
        // The array or the index of the target might read the element that the assignment
        // assigns, as `rows[0].length` does in `rows[rows[0].length] = new int[n + 1]` when it
        // evaluates to 0.  Then afterward the target's text might denote a different element than
        // the one that was assigned.  A method call might read the element too, as `index()` might
        // in `rows[index()] = new int[n + 1]`.  The selectors of a target such as `rows[0]`,
        // `rows[sizes[0]]`, `rows[s.length()]` (where `s` is a String), or `cube[0][0]` (where
        // `cube` is an `int[][][]`) do not read the assigned element.
        return result;
      }
      // For an array-element target, the test above handles the assignment itself.
      Predicate<String> selectorNamesTarget =
          arrayExpr instanceof ArrayAccess ? expression -> false : namesTarget;
      if (IndexUtil.selectorMightName(
          arrayExpr,
          selectorNamesTarget
              .or(namesAssignedInDims)
              .or(mightNameVariableAssignedIn(node.getTarget())))) {
        // The target was evaluated before the dimensions and before the assignment, so if
        // evaluating the dimensions, the target, or the assignment reassigns a variable that
        // selects the target, then afterward the target's text no longer denotes the array that was
        // assigned.  For example, `k = 1` reassigns `k` in `arrs[k] = new int[n][k = 1]`.  The
        // target itself reassigns `box` after reading `box.n` in
        // `rows[box.n + (box = other).width]`; its text is `rows[box.n + Box.width]`, because a
        // Java expression omits the qualifier `(box = other)` of the static field `Box.width`.  The
        // assignment itself changes `f` in `boxes[holder.f.length].f = new int[n + 1]` when
        // `holder` is `boxes[0]`.  A dimension that reassigns the target's variable but not its
        // selector, as in `h.arr = new int[one(h.arr = b) + n]`, does not change which variable the
        // target denotes; that variable holds the new array, and the filters below remove the facts
        // about its old value.
        return result;
      }
      JavaExpression dimExpr = JavaExpression.fromNode(dim);
      // An array element that the assignment assigns holds an array, so it is not an element of
      // primitive type, such as `sizes[0]` in `out[0] = new int[sizes[0]]` or in
      // `out[0] = new int[sizes[0] + 1]`.  But a method call might read the assigned element, as
      // `sizes()` might in `out[0] = new int[sizes()[0] + 1]`, so a fact about an expression that
      // contains a method call, other than one of `String.length()`, is not stored.  This is
      // consistent with the store, which discards the values of method calls when an array element
      // is assigned.
      Predicate<JavaExpression> expressionNamesTarget =
          arrayExpr instanceof ArrayAccess
              ? expression -> dependentTypesHelper.mightRead(expression, arrayExpr)
              : expression -> namesTarget.test(expression.toString());
      boolean dimNamesTarget = expressionNamesTarget.test(dimExpr);
      // An offset of a fact that is derived from the dimension is (a part of) an operand of the
      // dimension.  For an array-element target, `namesTarget` ignores method calls, so use
      // `mightRead`, which does not:  keep an offset such as `sizes[0]` in
      // `out[0] = new int[n + sizes[0]]`, but not `size()` in
      // `out[0] = new int[n + size()]`.  If `mightRead` is false of the whole dimension, then it is
      // false of each part, so there is no need to parse the offsets.  The facts from `in` are
      // filtered by `stalePrevious`, which does not depend on the dimension.
      Predicate<String> staleOffset;
      if (!(arrayExpr instanceof ArrayAccess)) {
        staleOffset = namesTarget;
      } else if (!dimNamesTarget) {
        staleOffset = expression -> false;
      } else {
        staleOffset =
            expression -> dependentTypesHelper.mightRead(expression, arrayExpr, targetPath);
      }
      // A later dimension might reassign a variable in the first dimension, as `n = m` does in
      // `a = new int[n][n = m]` and in `a = new int[m + n][n = 1]`.  Then the first dimension no
      // longer denotes the length of `a`, so no fact is stored for it (see the test of
      // `stalePrevious` below), for an operand that names the variable, such as `n`, or with an
      // offset that names the variable.  A fact is still stored for an operand that the later
      // dimension does not change, such as `m`, if it does not depend on the reassigned variable.
      // That is the role of `laterDimsMightChange`.
      // The qualifiers in `in` describe the state before the assignment, so their facts that name
      // the target are about the old array.  Remove those facts before combining the qualifiers
      // with the new bound, so that no fact about the old array is restored for the new array.
      // Also remove facts that name a variable that a dimension assigns, as `b` in
      // `a = new int[n][(b = c).length]`:  such a fact might come from the value of a node that was
      // computed before the assignment, so it would be about the old value of the variable.
      Predicate<String> stalePrevious = namesTarget.or(namesAssignedInDims);
      String arrayString = arrayExpr.toString();
      LessThanLengthOf newInfo =
          (LessThanLengthOf) UBQualifier.createUBQualifier(arrayString, "-1");
      // The dimension was evaluated before the assignment, so an expression in it that names the
      // target, such as `a.length` in `a = new int[i + a.length]`, is about the old array.  After
      // the assignment, the same text would name the new array.  So, store no fact for such an
      // expression, and store no fact whose offset is such an expression, such as the fact
      // `@LTLengthOf(value = "a", offset = "a.length - 1")` that would be derived for `i`.  Other
      // facts remain valid, such as `@LTEqLengthOf("a")` for `i`, which follows from the old
      // `a.length` being non-negative.  Likewise, store no fact for a dimension that names a
      // variable that a dimension assigns:  the dimension might have read the variable before the
      // assignment, as `sizes[box.n + (box = other).width]` reads `box.n`, but a Java expression
      // omits the qualifier `(box = other)` of the static field `Box.width`.
      if (!dimNamesTarget && !namesAssignedInDims.test(dimExpr.toString())) {
        UBQualifier previousQualifier =
            withoutFactsNaming(stalePrevious).apply(getUBQualifier(dim, in));
        UBQualifier combined = previousQualifier.combineFacts(newInfo);
        insertRefinedQualifier(result.getRegularStore(), dimExpr, combined);
      }
      propagateToOperands(
          newInfo,
          dim,
          in,
          result.getRegularStore(),
          stalePrevious,
          staleOffset.or(laterDimsMightChange),
          expressionNamesTarget.or(expression -> laterDimsMightChange.test(expression.toString())));
    }
    return result;
  }

  /**
   * A variable that an assignment assigns (null for an array element), and the location of the
   * assignment.
   *
   * @param variable the variable that the assignment assigns, or null if the assignment assigns an
   *     array element
   * @param path the path to the assignment, or null if it is not known
   */
  private record AssignedVariable(@Nullable VariableElement variable, @Nullable TreePath path) {}

  /**
   * Returns a predicate that is true of each Java expression that might name a variable that one of
   * {@code nodes} assigns. It is equivalent to {@link
   * DependentTypesHelper#mightNameVariableAssignedIn(String, Node...)}, but it scans {@code nodes}
   * only once, rather than once per expression.
   *
   * @param nodes nodes, possibly assignment nodes
   * @return a predicate that is true of each Java expression that might name a variable that one of
   *     {@code nodes} assigns
   */
  private Predicate<String> mightNameVariableAssignedIn(Node... nodes) {
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    List<AssignedVariable> assigned = new ArrayList<>();
    dependentTypesHelper.assignsVariableThat(
        (variable, path) -> {
          assigned.add(new AssignedVariable(variable, path));
          return false;
        },
        nodes);
    if (assigned.isEmpty()) {
      return expression -> false;
    }
    return expression -> {
      for (AssignedVariable a : assigned) {
        if (dependentTypesHelper.mightName(expression, a.variable(), a.path())) {
          return true;
        }
      }
      return false;
    };
  }

  /**
   * Returns a predicate that is true of each Java expression that might name the variable that
   * {@code target} assigns, or a predicate that is always false if {@code target} is not a local
   * variable, a field, or an array element.
   *
   * <p>If {@code target} is an array element, the predicate is true of each expression whose value
   * the assignment might change: each expression that contains an access of an array element that
   * might be the assigned one, or a method call other than {@code String.length()} (see {@link
   * DependentTypesHelper#mightRead(String, JavaExpression, TreePath)}). For example, after {@code
   * rows[0] = new int[n + 1]}, the text {@code rows[0].length} denotes the length of the new row.
   * But {@code cube[0][0] = new int[n + 1]}, where {@code cube} is an {@code int[][][]}, does not
   * change {@code cube[0]}.
   *
   * @param targetExpr the Java expression for {@code target}
   * @param target the left-hand side of an assignment
   * @return a predicate that is true of each Java expression that might name the variable that
   *     {@code target} assigns
   */
  private Predicate<String> mightNameAssignedVariable(JavaExpression targetExpr, Node target) {
    Tree targetTree = target.getTree();
    TreePath path = targetTree == null ? null : atypeFactory.getPath(targetTree);
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    if (targetExpr instanceof ArrayAccess) {
      // `mightName` ignores method calls.  `mightRead` assumes that each name in the expression
      // denotes the same variable at `path` as where the expression was written.
      return expression ->
          dependentTypesHelper.mightName(expression, null, path)
              || dependentTypesHelper.mightRead(expression, targetExpr, path);
    }
    VariableElement variable = IndexUtil.assignedVariable(targetExpr);
    if (variable == null) {
      return expression -> false;
    }
    return expression -> dependentTypesHelper.mightName(expression, variable, path);
  }

  /**
   * Returns true if evaluating one of {@code trees} might assign an array element or might call a
   * method or constructor that is not side-effect-free. An array element is assigned via an
   * assignment, a compound assignment, or an increment or decrement whose target is an array
   * access. A method or constructor that is not side-effect-free might assign any field or array
   * element, as the constructor of a local class whose field initializer assigns a field does.
   * Assignments of local variables and fields are not considered; see {@link
   * #mightNameVariableAssignedIn}. This method is conservative: it also examines the bodies of
   * lambda expressions and of classes, which might not be evaluated.
   *
   * @param trees expressions in the source code
   * @return true if evaluating one of {@code trees} might assign an array element or might call a
   *     method or constructor that is not side-effect-free
   */
  private boolean mightWriteHeap(List<? extends ExpressionTree> trees) {
    /* Sets {@code found} if the scanned tree might write the heap. */
    class HeapWriteFinder extends TreeScanner<Void, Void> {
      /* True if the scanned tree might write an array element or call an impure method. */
      boolean found = false;

      @Override
      public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
        if (!atypeFactory.isSideEffectFree(TreeUtils.elementFromUse(tree))) {
          found = true;
        }
        return super.visitMethodInvocation(tree, p);
      }

      @Override
      public Void visitNewClass(NewClassTree tree, Void p) {
        if (!atypeFactory.isSideEffectFree(TreeUtils.elementFromUse(tree))) {
          found = true;
        }
        return super.visitNewClass(tree, p);
      }

      /*
       * Sets {@code found} if {@code target} is an array access.
       *
       * @param target the target of an assignment, compound assignment, increment, or decrement
       */
      void checkTarget(ExpressionTree target) {
        if (TreeUtils.withoutParens(target) instanceof ArrayAccessTree) {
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
    HeapWriteFinder finder = new HeapWriteFinder();
    finder.scan(trees, null);
    return finder.found;
  }

  /**
   * Returns true if the value of {@code expression} might depend on the heap: that is, if {@code
   * expression} contains an array access, a method call other than {@code String.length()}, or an
   * access of a field that is not final, or if it cannot be parsed at {@code path}. A method that
   * is not side-effect-free might change the value of such an expression. For example, a call in a
   * dimension of an array creation might assign the field {@code sf} that another dimension reads.
   *
   * @param expression a Java expression
   * @param path the location at which to parse {@code expression}, or null if it is not known
   * @return true if the value of {@code expression} might depend on the heap
   */
  private boolean mightReadHeap(String expression, @Nullable TreePath path) {
    if (path == null) {
      return true;
    }
    JavaExpression expr;
    try {
      expr = StringToJavaExpression.atPath(expression, path, atypeFactory.getChecker());
    } catch (JavaExpressionParseException e) {
      return true;
    }
    boolean[] result = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitArrayAccess(ArrayAccess arrayAccessExpr, Void p) {
        result[0] = true;
        return null;
      }

      @Override
      protected Void visitMethodCall(MethodCall methodCallExpr, Void p) {
        if (!methodCallExpr.getElement().equals(stringLengthMethod)) {
          result[0] = true;
          return null;
        }
        return super.visitMethodCall(methodCallExpr, p);
      }

      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccessExpr, Void p) {
        if (!fieldAccessExpr.isFinal()) {
          result[0] = true;
          return null;
        }
        return super.visitFieldAccess(fieldAccessExpr, p);
      }
    }.scan(expr, null);
    return result[0] || expr.containsUnknown();
  }

  /**
   * Returns a function that removes from a qualifier each fact that has an expression for which
   * {@code remove} is true. The function is for qualifiers that were computed before an assignment,
   * with {@code remove} true of expressions that might name the assigned variable, such as one from
   * {@link #mightNameAssignedVariable}: their facts that name the assigned variable describe its
   * old value.
   *
   * @param remove true of each expression whose facts to remove
   * @return a function that removes from a qualifier each fact that has an expression for which
   *     {@code remove} is true
   */
  private static UnaryOperator<UBQualifier> withoutFactsNaming(Predicate<String> remove) {
    return qualifier ->
        qualifier instanceof LessThanLengthOf ltlQualifier
            ? ltlQualifier.removeExpressions(remove)
            : qualifier;
  }

  /**
   * Returns {@code value} without each sequence-offset pair of its upper bound in which the
   * sequence or the offset might name {@code variable}. For example, for the assignment {@code i =
   * x}, if the value of {@code x} is {@code @LTLengthOf(value = {"a", "b"}, offset = {"i", "0"})},
   * then this method returns {@code @LTLengthOf("b")}, which {@link #processCommonAssignment}
   * stores as {@code i}'s value after the assignment.
   */
  @Override
  protected @Nullable CFValue valueNotNaming(
      CFValue value, @Nullable VariableElement variable, @Nullable TreePath path) {
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    UBQualifier qualifier =
        withoutFactsNaming(expression -> dependentTypesHelper.mightName(expression, variable, path))
            .apply(getUBQualifier(atypeFactory.getQualifierHierarchy(), value));
    return analysis.createSingleAnnotationValue(
        atypeFactory.convertUBQualifierToAnnotation(qualifier), value.getUnderlyingType());
  }

  /**
   * {@code node} is known to be {@code typeOfNode}. If the node is a plus or a minus then the types
   * of the left and right operands can be refined to include offsets. If the node is a
   * multiplication, its operands can also be refined. See {@link
   * #propagateToAdditionOperand(LessThanLengthOf, Node, Node, boolean, TransferInput, CFStore,
   * Predicate, Predicate, Predicate)}, {@link #propagateToSubtractionOperands(LessThanLengthOf,
   * NumericalSubtractionNode, TransferInput, CFStore, Predicate, Predicate, Predicate)}, and {@link
   * #propagateToMultiplicationOperand(LessThanLengthOf, Node, Node, boolean, TransferInput,
   * CFStore, Predicate, Predicate, Predicate)} for details.
   *
   * <p>This method does not use or store certain facts about expressions whose values might have
   * changed since {@code node} was evaluated. It removes from each operand's qualifier from {@code
   * in} each fact that has an expression for which {@code stalePrevious} is true. It stores no
   * qualifier for an operand for which {@code staleOperand} is true, and it removes from each
   * stored qualifier each fact whose offset is an expression for which {@code staleOffset} is true.
   *
   * @param typeOfNode the type of {@code node}
   * @param node a node
   * @param in a TransferInput
   * @param store location to store the refined types
   * @param stalePrevious true of each expression whose facts to remove from the qualifiers in
   *     {@code in}
   * @param staleOffset true of each expression that must not be the offset of a stored fact
   * @param staleOperand true of each operand for which to store no fact
   */
  private void propagateToOperands(
      LessThanLengthOf typeOfNode,
      Node node,
      TransferInput<CFValue, CFStore> in,
      CFStore store,
      Predicate<String> stalePrevious,
      Predicate<String> staleOffset,
      Predicate<JavaExpression> staleOperand) {
    if (node instanceof NumericalAdditionNode nan) {
      Node right = nan.getRightOperand();
      Node left = nan.getLeftOperand();
      propagateToAdditionOperand(
          typeOfNode, left, right, true, in, store, stalePrevious, staleOffset, staleOperand);
      propagateToAdditionOperand(
          typeOfNode, right, left, false, in, store, stalePrevious, staleOffset, staleOperand);
    } else if (node instanceof NumericalSubtractionNode nsn) {
      propagateToSubtractionOperands(
          typeOfNode, nsn, in, store, stalePrevious, staleOffset, staleOperand);
    } else if (node instanceof NumericalMultiplicationNode nmn) {
      if (atypeFactory.hasLowerBoundTypeByClass(node, Positive.class)) {
        Node right = nmn.getRightOperand();
        Node left = nmn.getLeftOperand();
        propagateToMultiplicationOperand(
            typeOfNode, left, right, true, in, store, stalePrevious, staleOffset, staleOperand);
        propagateToMultiplicationOperand(
            typeOfNode, right, left, false, in, store, stalePrevious, staleOffset, staleOperand);
      }
    }
  }

  /**
   * {@code other} times {@code node} is known to be {@code typeOfMultiplication}.
   *
   * <p>This implies that if {@code other} is positive, then {@code node} is {@code
   * typeOfMultiplication}. If {@code other} is greater than 1, then {@code node} is {@code
   * typeOfMultiplication} plus 1. These are cases 2 and 3, respectively.
   *
   * @param typeOfMultiplication type of {@code other * node}
   * @param node the Node to refine
   * @param other the Node multiplied by {@code node}
   * @param otherIsEvaluatedLater true if {@code other} is evaluated after {@code node}
   * @param in a TransferInput
   * @param store location to store the refined type
   * @param stalePrevious see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOffset see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOperand see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   */
  private void propagateToMultiplicationOperand(
      LessThanLengthOf typeOfMultiplication,
      Node node,
      Node other,
      boolean otherIsEvaluatedLater,
      TransferInput<CFValue, CFStore> in,
      CFStore store,
      Predicate<String> stalePrevious,
      Predicate<String> staleOffset,
      Predicate<JavaExpression> staleOperand) {
    if (atypeFactory.hasLowerBoundTypeByClass(other, Positive.class)) {
      Tree otherTree = other.getTree();
      Long minValue =
          otherTree == null
              ? null
              : ValueCheckerUtils.getMinValue(
                  otherTree, atypeFactory.getValueAnnotatedTypeFactory());
      UBQualifier typeOfNode =
          (minValue != null && minValue > 1)
              ? typeOfMultiplication.plusOffset(1)
              : typeOfMultiplication;
      UBQualifier qual = withoutFactsNaming(stalePrevious).apply(getUBQualifier(node, in));
      UBQualifier newQual = qual.combineFacts(typeOfNode);
      insertOperandValue(
          node, other, otherIsEvaluatedLater, newQual, store, staleOffset, staleOperand);
    }
  }

  /**
   * The subtraction node, {@code node}, is known to be {@code typeOfSubtraction}.
   *
   * <p>This means that the left node is less than or equal to the length of the array when the
   * right node is subtracted from the left node. Note that unlike {@link
   * #propagateToAdditionOperand(LessThanLengthOf, Node, Node, boolean, TransferInput, CFStore,
   * Predicate, Predicate, Predicate)} and {@link
   * #propagateToMultiplicationOperand(LessThanLengthOf, Node, Node, boolean, TransferInput,
   * CFStore, Predicate, Predicate, Predicate)}, this method takes the NumericalSubtractionNode
   * instead of the two operand nodes. This implements case 4.
   *
   * @param typeOfSubtraction type of node
   * @param node subtraction node that has typeOfSubtraction
   * @param in a TransferInput
   * @param store location to store the refined type
   * @param stalePrevious see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOffset see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOperand see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   */
  private void propagateToSubtractionOperands(
      LessThanLengthOf typeOfSubtraction,
      NumericalSubtractionNode node,
      TransferInput<CFValue, CFStore> in,
      CFStore store,
      Predicate<String> stalePrevious,
      Predicate<String> staleOffset,
      Predicate<JavaExpression> staleOperand) {
    UBQualifier left =
        withoutFactsNaming(stalePrevious).apply(getUBQualifier(node.getLeftOperand(), in));
    UBQualifier newInfo = typeOfSubtraction.minusOffset(node.getRightOperand(), atypeFactory);

    UBQualifier newLeft = left.combineFacts(newInfo);
    insertOperandValue(
        node.getLeftOperand(),
        node.getRightOperand(),
        true,
        newLeft,
        store,
        staleOffset,
        staleOperand);
  }

  /**
   * Refines the type of {@code operand} to {@code typeOfAddition} plus {@code other}. If {@code
   * other} is non-negative, then {@code operand} is also less than the length of the arrays in
   * {@code typeOfAddition}. If {@code other} is positive, then {@code operand} is also less than
   * the length of the arrays in {@code typeOfAddition} plus 1. These are cases 5, 6, and 7.
   *
   * @param typeOfAddition type of {@code operand + other}
   * @param operand the Node to refine
   * @param other the Node added to {@code operand}
   * @param otherIsEvaluatedLater true if {@code other} is evaluated after {@code operand}
   * @param in a TransferInput
   * @param store location to store the refined types
   * @param stalePrevious see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOffset see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOperand see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   */
  private void propagateToAdditionOperand(
      LessThanLengthOf typeOfAddition,
      Node operand,
      Node other,
      boolean otherIsEvaluatedLater,
      TransferInput<CFValue, CFStore> in,
      CFStore store,
      Predicate<String> stalePrevious,
      Predicate<String> staleOffset,
      Predicate<JavaExpression> staleOperand) {
    UBQualifier operandQual = withoutFactsNaming(stalePrevious).apply(getUBQualifier(operand, in));
    UBQualifier newQual = operandQual.combineFacts(typeOfAddition.plusOffset(other, atypeFactory));

    // If the node is NonNegative, add an LTEL to the qual. If Positive, add an LTL.
    if (atypeFactory.hasLowerBoundTypeByClass(other, Positive.class)) {
      newQual = newQual.combineFacts(typeOfAddition.plusOffset(1));
    } else if (atypeFactory.hasLowerBoundTypeByClass(other, NonNegative.class)) {
      newQual = newQual.combineFacts(typeOfAddition);
    }
    insertOperandValue(
        operand, other, otherIsEvaluatedLater, newQual, store, staleOffset, staleOperand);
  }

  /**
   * Inserts {@code qualifier}, without its facts whose offset satisfies {@code staleOffset}, into
   * {@code store} as the value of {@code operand}, unless {@code operand} satisfies {@code
   * staleOperand}, evaluating {@code operand} itself might reassign a variable that {@code operand}
   * names, or evaluating {@code other} after {@code operand} might reassign a variable that {@code
   * operand} names. For example, in {@code n + (n = 1)}, a bound that is derived from the sum
   * describes the old value of {@code n}, so the bound must not be stored for {@code n}. But in
   * {@code (n = size) + n}, the right operand {@code n} is read after the assignment, so a bound
   * that is derived from the sum describes the current value of {@code n}. Also removes each fact
   * whose offset names a variable that {@code operand} or {@code other} assigns: the offset might
   * have been read before the assignment.
   *
   * @param operand an operand of a binary operation
   * @param other the other operand of the binary operation
   * @param otherIsEvaluatedLater true if {@code other} is evaluated after {@code operand}
   * @param qualifier the refined qualifier of {@code operand}
   * @param store location to store the refined type
   * @param staleOffset see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOperand see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   */
  private void insertOperandValue(
      Node operand,
      Node other,
      boolean otherIsEvaluatedLater,
      UBQualifier qualifier,
      CFStore store,
      Predicate<String> staleOffset,
      Predicate<JavaExpression> staleOperand) {
    JavaExpression operandJe = JavaExpression.fromNode(operand);
    String operandString = operandJe.toString();
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    if (staleOperand.test(operandJe)
        // `operand` itself might reassign a variable that it names after reading the variable, as
        // `sizes[box.n + (box = other).width]` reads `box.n` before it reassigns `box`.  Its Java
        // expression `sizes[box.n + Box.width]` omits the qualifier `(box = other)` of the static
        // field `Box.width`, and afterward it would name a different element.
        || dependentTypesHelper.mightNameVariableAssignedIn(operandString, operand)
        || (otherIsEvaluatedLater
            && dependentTypesHelper.mightNameVariableAssignedIn(operandString, other))) {
      return;
    }
    if (qualifier instanceof LessThanLengthOf ltlQualifier) {
      // An offset that names a variable that `operand` or `other` assigns might have been read
      // before the assignment, as `box.n` is in `box.n + (box = other).width`, where the offset
      // `box.n` of the right operand is read before `box` is reassigned.
      Predicate<String> namesAssignedInOperands = mightNameVariableAssignedIn(operand, other);
      qualifier = ltlQualifier.removeOffsets(staleOffset.or(namesAssignedInOperands));
    }
    insertRefinedQualifier(store, operandJe, qualifier);
  }

  /**
   * Case 8: if x &lt; y, and y has a type that is related to the length of an array, then x has the
   * same type, with an offset that is one less.
   */
  @Override
  protected void refineGT(
      Node larger,
      AnnotationMirror largerAnno,
      Node smaller,
      AnnotationMirror smallerAnno,
      CFStore store,
      TransferInput<CFValue, CFStore> in) {
    // larger > smaller
    UBQualifier largerQual = qualifierWithoutStaleFacts(larger, largerAnno, smaller);
    // larger + 1 >= smaller
    UBQualifier largerQualPlus1 = largerQual.plusOffset(1);
    UBQualifier rightQualifier = qualifierWithoutStaleFacts(smaller, smallerAnno, larger);
    UBQualifier refinedRight = rightQualifier.combineFacts(largerQualPlus1);

    // See refineGTE.
    Predicate<String> assignedInLarger = mightNameVariableAssignedIn(larger);
    Predicate<String> assignedInOperands = mightNameVariableAssignedIn(larger, smaller);
    if (largerQualPlus1.isLessThanLengthQualifier()) {
      propagateToOperands(
          (LessThanLengthOf) largerQualPlus1,
          smaller,
          in,
          store,
          assignedInOperands,
          assignedInLarger,
          expression -> assignedInLarger.test(expression.toString()));
    }

    refineSubtrahendWithOffset(larger, smaller, true, in, store, assignedInOperands);

    JavaExpression rightJe = JavaExpression.fromNode(smaller);
    if (!mightBeReassignedAfterRead(rightJe, smaller, larger)) {
      insertRefinedQualifier(store, rightJe, refinedRight);
    }
  }

  /**
   * Returns the upper bound qualifier of {@code operand}, an operand of a comparison, without each
   * fact that might describe the old value of a variable that the comparison reassigns.
   *
   * <p>If any fact of an operand might be stale, then {@link IndexRefinementInfo} gives the top
   * annotation for the operand. In that case, this method recovers the facts that name no variable
   * that the comparison reassigns. For example, in {@code limit > i + positiveOf(a = shorter)},
   * where {@code limit} is {@code @LTLengthOf({"a", "b"})}, the result is {@code @LTLengthOf("b")}.
   *
   * @param operand an operand of a comparison
   * @param anno the annotation that {@link IndexRefinementInfo} gives for {@code operand}
   * @param other the other operand of the comparison
   * @return the upper bound qualifier of {@code operand}, without stale facts
   */
  private UBQualifier qualifierWithoutStaleFacts(Node operand, AnnotationMirror anno, Node other) {
    UpperBoundChecker ubChecker = (UpperBoundChecker) atypeFactory.getChecker();
    UBQualifier qualifier = UBQualifier.createUBQualifier(anno, ubChecker);
    if (!qualifier.isUnknown()) {
      return qualifier;
    }
    AnnotationMirror recovered = annotationWithoutFactsAssignedIn(operand, operand, other);
    return recovered == null ? qualifier : UBQualifier.createUBQualifier(recovered, ubChecker);
  }

  /**
   * Case 9: if x &le; y, and y has a type that is related to the length of an array, then x has the
   * same type.
   */
  @Override
  protected void refineGTE(
      Node left,
      AnnotationMirror leftAnno,
      Node right,
      AnnotationMirror rightAnno,
      CFStore store,
      TransferInput<CFValue, CFStore> in) {
    UBQualifier leftQualifier = qualifierWithoutStaleFacts(left, leftAnno, right);
    UBQualifier rightQualifier = qualifierWithoutStaleFacts(right, rightAnno, left);
    // A literal qualifier denotes an exact value, but left is only an upper bound on right, so a
    // literal left qualifier yields no refinement of right.
    UBQualifier refinedRight =
        leftQualifier.isLiteral() ? rightQualifier : rightQualifier.combineFacts(leftQualifier);

    // An operand might reassign a variable after the other operand, or a part of an operand, read
    // it.  For example, in `i + j < (j = n)`, the left operand reads the old `j`.  Then a fact that
    // is derived from the comparison describes the old value of the variable, so do not store a
    // fact about an expression that names such a variable, and do not store a fact whose offset
    // names such a variable.  Except when refining `right` itself (see mightBeReassignedAfterRead),
    // the order of the operands is not taken into account, which is conservative.  The qualifiers
    // of the operands themselves contain no stale facts; see qualifierWithoutStaleFacts.
    Predicate<String> assignedInLeft = mightNameVariableAssignedIn(left);
    Predicate<String> assignedInOperands = mightNameVariableAssignedIn(left, right);
    if (leftQualifier.isLessThanLengthQualifier()) {
      propagateToOperands(
          (LessThanLengthOf) leftQualifier,
          right,
          in,
          store,
          assignedInOperands,
          assignedInLeft,
          expression -> assignedInLeft.test(expression.toString()));
    }

    refineSubtrahendWithOffset(left, right, false, in, store, assignedInOperands);

    JavaExpression rightJe = JavaExpression.fromNode(right);
    if (!mightBeReassignedAfterRead(rightJe, right, left)) {
      insertRefinedQualifier(store, rightJe, refinedRight);
    }
  }

  /**
   * Refines the subtrahend in a subtraction which is greater than or equal to a certain offset. The
   * type of the subtrahend is refined to the type of the minuend with the offset added. This is
   * case 10.
   *
   * <p>This is based on the fact that if {@code (minuend - subtrahend) >= offset}, and {@code
   * minuend + o < l}, then {@code subtrahend + o + offset < l}.
   *
   * <p>If {@code gtNode} is not a {@link NumericalSubtractionNode}, the method does nothing.
   *
   * @param gtNode the node that is greater than or equal to the offset
   * @param offsetNode a node part of the offset
   * @param offsetAddOne if true, add one to the offset
   * @param in input of the transfer function
   * @param store location to store the refined types
   * @param stale true of each expression that might name a variable that the comparison of {@code
   *     gtNode} and {@code offsetNode} reassigns. No fact is stored for such an expression, no fact
   *     is derived from such an expression, and the facts in the qualifiers in {@code in} that name
   *     such an expression are not used.
   */
  private void refineSubtrahendWithOffset(
      Node gtNode,
      Node offsetNode,
      boolean offsetAddOne,
      TransferInput<CFValue, CFStore> in,
      CFStore store,
      Predicate<String> stale) {
    if (gtNode instanceof NumericalSubtractionNode subtractionNode) {

      Node minuend = subtractionNode.getLeftOperand();
      Node subtrahend = subtractionNode.getRightOperand();
      JavaExpression subtrahendJe = JavaExpression.fromNode(subtrahend);
      if (stale.test(subtrahendJe.toString())
          || stale.test(JavaExpression.fromNode(offsetNode).toString())) {
        return;
      }
      // If the comparison reassigns a variable that the minuend names, then the store in `in` might
      // describe the new value of the variable, as in `x - y >= limits(x = t).ZERO` where `ZERO` is
      // a static field.  Use the value that the analysis computed when the minuend was evaluated.
      UBQualifier minuendQual =
          stale.test(JavaExpression.fromNode(minuend).toString())
              ? getUBQualifier(atypeFactory.getQualifierHierarchy(), analysis.getValue(minuend))
              : getUBQualifier(minuend, in);
      minuendQual = withoutFactsNaming(stale).apply(minuendQual);
      UBQualifier subtrahendQual = withoutFactsNaming(stale).apply(getUBQualifier(subtrahend, in));

      UBQualifier newQual =
          subtrahendQual.combineFacts(
              minuendQual.plusOffset(offsetNode, atypeFactory).plusOffset(offsetAddOne ? 1 : 0));
      insertRefinedQualifier(store, subtrahendJe, newQual);
    }
  }

  /** Implements case 11. */
  @Override
  protected TransferResult<CFValue, CFStore> strengthenAnnotationOfEqualTo(
      TransferResult<CFValue, CFStore> res,
      Node firstNode,
      Node secondNode,
      CFValue firstValue,
      CFValue secondValue,
      boolean notEqualTo) {
    TransferResult<CFValue, CFStore> result =
        super.strengthenAnnotationOfEqualTo(
            res, firstNode, secondNode, firstValue, secondValue, notEqualTo);
    IndexRefinementInfo rfi = new IndexRefinementInfo(result, analysis, firstNode, secondNode);
    AnnotationMirror leftAnno = rfi.leftAnno;
    AnnotationMirror rightAnno = rfi.rightAnno;
    if (leftAnno == null || rightAnno == null || rfi.replacedStaleAnno) {
      // IndexRefinementInfo gives the top annotation for an operand whose annotation might name a
      // variable that is reassigned after the annotation was computed, as the fact about `a` in
      // `i == (a = c).length`:  it would describe the old value of the variable.  Refine with the
      // facts that do not name a variable that an operand reassigns.
      leftAnno = annotationWithoutFactsAssignedIn(rfi.left, firstNode, secondNode);
      rightAnno = annotationWithoutFactsAssignedIn(rfi.right, firstNode, secondNode);
      if (leftAnno == null || rightAnno == null) {
        return result;
      }
    }

    CFStore equalsStore = notEqualTo ? rfi.elseStore : rfi.thenStore;
    CFStore notEqualStore = notEqualTo ? rfi.thenStore : rfi.elseStore;

    // An operand might reassign a variable after the other operand read it, as `n = 1` does in
    // `n != a.length - (n = 1)`.  Then a fact that is derived from the comparison describes the old
    // value of the variable, so refineEq and refineNeqSequenceLength store no fact about such an
    // expression (see mightDenoteOtherValueAfter).
    refineEq(rfi.left, leftAnno, rfi.right, rightAnno, equalsStore, firstNode, secondNode);

    refineNeqSequenceLength(rfi.left, rfi.right, rightAnno, notEqualStore, firstNode, secondNode);
    refineNeqSequenceLength(rfi.right, rfi.left, leftAnno, notEqualStore, firstNode, secondNode);
    return rfi.newResult;
  }

  /**
   * Returns the upper bound annotation of {@code node}, without each fact that might name a
   * variable that {@code firstNode} or {@code secondNode} reassigns. Returns null if the analysis
   * has no value for {@code node}.
   *
   * @param node an operand of a comparison
   * @param firstNode the first operand of the comparison
   * @param secondNode the second operand of the comparison
   * @return the upper bound annotation of {@code node}, without each fact that might name a
   *     variable that {@code firstNode} or {@code secondNode} reassigns, or null
   */
  private @Nullable AnnotationMirror annotationWithoutFactsAssignedIn(
      Node node, Node firstNode, Node secondNode) {
    CFValue value = analysis.getValue(node);
    if (value == null) {
      return null;
    }
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    UBQualifier qualifier =
        withoutFactsNaming(expression ->
                dependentTypesHelper.mightNameVariableAssignedIn(expression, firstNode, secondNode))
            .apply(getUBQualifier(atypeFactory.getQualifierHierarchy(), value));
    return atypeFactory.convertUBQualifierToAnnotation(qualifier);
  }

  /**
   * Refines the types of the left and right nodes to the combination of the left and right
   * annotations that {@link UBQualifier#combineFacts} computes.
   *
   * <p>Does not refine an expression that might denote a different value after the comparison than
   * the one that was compared (see {@link #mightDenoteOtherValueAfter}).
   *
   * @param left the left operand of an equality comparison
   * @param leftAnno the upper bound annotation of {@code left}
   * @param right the right operand of the equality comparison
   * @param rightAnno the upper bound annotation of {@code right}
   * @param store the store in which the operands are equal, which this method side-effects
   * @param firstNode the first operand of the comparison, which contains {@code left} or {@code
   *     right}
   * @param secondNode the second operand of the comparison
   */
  private void refineEq(
      Node left,
      AnnotationMirror leftAnno,
      Node right,
      AnnotationMirror rightAnno,
      CFStore store,
      Node firstNode,
      Node secondNode) {
    UBQualifier leftQualifier =
        UBQualifier.createUBQualifier(leftAnno, (UpperBoundChecker) atypeFactory.getChecker());
    UBQualifier rightQualifier =
        UBQualifier.createUBQualifier(rightAnno, (UpperBoundChecker) atypeFactory.getChecker());
    UBQualifier refined = rightQualifier.combineFacts(leftQualifier);

    List<Node> internals = new ArrayList<>(splitAssignments(right));
    internals.addAll(splitAssignments(left));
    for (Node internal : internals) {
      JavaExpression je = JavaExpression.fromNode(internal);
      if (!mightDenoteOtherValueAfter(internal, je, firstNode, secondNode)) {
        insertRefinedQualifier(store, je, refined);
      }
    }
  }

  /**
   * If lengthAccess node is a sequence length field or method access (optionally with a constant
   * offset subtracted) and the other node is less than or equal to that sequence length (minus the
   * offset), then refine the other node's type to less than the sequence length (minus the offset).
   * This is case 12.
   *
   * <p>Does not refine an expression of the other node that might denote a different value after
   * the comparison than the one that was compared (see {@link #mightDenoteOtherValueAfter}), as
   * {@code n} in {@code n != a.length - (n = 1)}: the refinement would describe the value of the
   * variable before the reassignment. Likewise, does nothing if the sequence might name a variable
   * that either node reassigns.
   *
   * @param lengthAccess an operand of a comparison, possibly a sequence length access
   * @param otherNode the other operand of the comparison
   * @param otherNodeAnno the upper bound annotation of {@code otherNode}
   * @param store the store in which the operands are not equal, which this method side-effects
   * @param firstNode the first operand of the comparison
   * @param secondNode the second operand of the comparison
   */
  private void refineNeqSequenceLength(
      Node lengthAccess,
      Node otherNode,
      AnnotationMirror otherNodeAnno,
      CFStore store,
      Node firstNode,
      Node secondNode) {
    Predicate<String> assignedInOperands = mightNameVariableAssignedIn(lengthAccess, otherNode);

    // If lengthAccess is "receiver.length - c" where c is an integer constant,
    // then lengthOffset is "c".
    int lengthOffset = 0;
    if (lengthAccess instanceof NumericalSubtractionNode subtraction) {
      Node offsetNode = subtraction.getRightOperand();
      Long offsetValue =
          ValueCheckerUtils.getExactValue(
              offsetNode.getTree(), atypeFactory.getValueAnnotatedTypeFactory());
      if (offsetValue != null
          && offsetValue > Integer.MIN_VALUE
          && offsetValue <= Integer.MAX_VALUE) {
        lengthOffset = offsetValue.intValue();
        lengthAccess = subtraction.getLeftOperand();
      } else {
        // Subtraction of non-constant expressions is not supported
        return;
      }
    }

    JavaExpression receiver = null;
    if (NodeUtils.isArrayLengthFieldAccess(lengthAccess)) {
      FieldAccess fa =
          (FieldAccess) JavaExpression.fromNodeFieldAccess((FieldAccessNode) lengthAccess);
      receiver = fa.getReceiver();

    } else if (atypeFactory.getMethodIdentifier().isLengthOfMethodInvocation(lengthAccess)) {
      JavaExpression ma = JavaExpression.fromNode(lengthAccess);
      if (ma instanceof MethodCall mc) {
        receiver = mc.getReceiver();
      }
    }

    if (receiver != null
        && !receiver.containsUnknown()
        && !assignedInOperands.test(receiver.toString())) {
      UBQualifier otherQualifier =
          UBQualifier.createUBQualifier(
              otherNodeAnno, (UpperBoundChecker) atypeFactory.getChecker());
      String sequence = receiver.toString();
      // Check if otherNode + c - 1 < receiver.length
      if (otherQualifier.hasSequenceWithOffset(sequence, lengthOffset - 1)) {
        // Add otherNode + c < receiver.length
        UBQualifier newQualifier =
            UBQualifier.createUBQualifier(sequence, Integer.toString(lengthOffset));
        otherQualifier = otherQualifier.combineFacts(newQualifier);
        for (Node internal : splitAssignments(otherNode)) {
          JavaExpression leftJe = JavaExpression.fromNode(internal);
          if (!mightDenoteOtherValueAfter(internal, leftJe, firstNode, secondNode)) {
            store.insertValue(leftJe, atypeFactory.convertUBQualifierToAnnotation(otherQualifier));
          }
        }
      }
    }
  }

  /**
   * If some Node a is known to be less than the length of some array, x, then the type of a + b
   * is @LTLengthOf(value="x", offset="-b"). If b is known to be less than the length of some other
   * array, y, then the type of a + b is @LTLengthOf(value={"x", "y"}, offset={"-b", "-a"}).
   *
   * <p>Alternatively, if a is known to be less than the length of x when some offset, o, is added
   * to a (the type of a is @LTLengthOf(value="x", offset="o")), then the type of a + b
   * is @LTLengthOf(value="x",offset="o - b"). (Note, if "o - b" can be computed, then it is and the
   * result is used in the annotation.)
   *
   * <p>In addition, if expression i has type @LTLengthOf(value = "f2", offset = "f1.length") int
   * and expression j is less than or equal to the length of f1, then the type of i + j is
   * {@code @LTLengthOf("f2")}.
   *
   * <p>These three cases correspond to cases 13-15.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitNumericalAddition(
      NumericalAdditionNode n, TransferInput<CFValue, CFStore> in) {
    // type of  leftNode + rightNode  is  glb(t, s) where
    // t = minusOffset(type(leftNode), rightNode) and
    // s = minusOffset(type(rightNode), leftNode)

    UBQualifier left = getUBQualifierForAddition(n.getLeftOperand(), in);
    UBQualifier t = left.minusOffset(n.getRightOperand(), atypeFactory);

    UBQualifier right = getUBQualifierForAddition(n.getRightOperand(), in);
    UBQualifier s = right.minusOffset(n.getLeftOperand(), atypeFactory);

    UBQualifier glb = t.combineFacts(s);
    if (left.isLessThanLengthQualifier() && right.isLessThanLengthQualifier()) {
      // If expression i has type @LTLengthOf(value = "f2", offset = "f1.length") int and
      // expression j is less than or equal to the length of f1, then the type of i + j is
      // @LTLengthOf("f2").
      UBQualifier r = removeSequenceLengths((LessThanLengthOf) left, (LessThanLengthOf) right);
      glb = glb.combineFacts(r);
      UBQualifier l = removeSequenceLengths((LessThanLengthOf) right, (LessThanLengthOf) left);
      glb = glb.combineFacts(l);
    }

    return createTransferResult(n, in, glb);
  }

  /**
   * Returns the result of adding i to j.
   *
   * <p>When expression i has type {@code @LTLengthOf(value = "f2", offset = "f1.length") int} and
   * expression j is less than or equal to the length of f1, then the type of i + j
   * is @LTLengthOf("f2").
   *
   * <p>When expression i has type {@code @LTLengthOf (value = "f2", offset = "f1.length - 1") int}
   * and expression j is less than the length of f1, then the type of i + j is @LTLengthOf("f2").
   *
   * @param i the type of the expression added to j
   * @param j the type of the expression added to i
   * @return the type of i + j
   */
  private UBQualifier removeSequenceLengths(LessThanLengthOf i, LessThanLengthOf j) {
    List<String> lessThan = new ArrayList<>();
    List<String> lessThanOrEqual = new ArrayList<>();
    for (String sequence : i.getSequences()) {
      if (i.isLessThanLengthOf(sequence)) {
        lessThan.add(sequence);
      } else if (i.hasSequenceWithOffset(sequence, -1)) {
        lessThanOrEqual.add(sequence);
      }
    }
    // Creates a qualifier that is the same a j with the array.length offsets removed. If
    // an offset doesn't have an array.length, then the offset/array pair is removed. If
    // there are no such pairs, Unknown is returned.
    UBQualifier lessThanEqQ = j.removeSequenceLengthAccess(lessThanOrEqual);
    // Creates a qualifier that is the same a j with the array.length - 1 offsets removed. If
    // an offset doesn't have an array.length, then the offset/array pair is removed. If
    // there are no such pairs, Unknown is returned.
    UBQualifier lessThanQ = j.removeSequenceLengthAccessAndNeg1(lessThan);

    return lessThanEqQ.combineFacts(lessThanQ);
  }

  /**
   * If some Node a is known to be less than the length of some sequence x, then the type of a - b
   * is @LTLengthOf(value="x", offset="b"). If b is known to be less than the length of some other
   * sequence, this doesn't add any information about the type of a - b. But, if b is non-negative
   * or positive, then a - b should keep the types of a. This corresponds to cases 16 and 17.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitNumericalSubtraction(
      NumericalSubtractionNode n, TransferInput<CFValue, CFStore> in) {
    UBQualifier left = getUBQualifier(n.getLeftOperand(), in);
    UBQualifier leftWithOffset = left.plusOffset(n.getRightOperand(), atypeFactory);
    if (atypeFactory.hasLowerBoundTypeByClass(n.getRightOperand(), NonNegative.class)
        || atypeFactory.hasLowerBoundTypeByClass(n.getRightOperand(), Positive.class)) {
      // If the right side of the expression is NN or POS, then all the left side's
      // annotations should be kept.
      if (left.isLessThanLengthQualifier()) {
        leftWithOffset = left.combineFacts(leftWithOffset);
      }
    }

    // If the result of a numerical subtraction would be LTEL(b) or LTL(b), and b is HSS(a,
    // from, to), and the subtraction node itself is i - from where i is LTEL(b), then the
    // result is LTEL(a).  If i is LTL(b) instead, the result is LTL(a).

    if (leftWithOffset.isLessThanLengthQualifier()) {

      LessThanLengthOf subtractionResult = (LessThanLengthOf) leftWithOffset;

      for (String b : subtractionResult.getSequences()) {
        if (subtractionResult.hasSequenceWithOffset(b, -1)
            || subtractionResult.hasSequenceWithOffset(b, 0)) {

          TreePath currentPath = this.atypeFactory.getPath(n.getTree());
          JavaExpression je;
          try {
            je = UpperBoundVisitor.parseJavaExpressionString(b, atypeFactory, currentPath);
          } catch (NullPointerException npe) {
            // I have no idea why this seems to happen only on a few JDK classes.  It
            // appears to only happen during the preprocessing step - the NPE is thrown
            // while trying to find the enclosing class of a class tree, which is null.
            // I can't find a reproducible test case that's smaller than the size of
            // DualPivotQuicksort.  Since this refinement is optional, but useful
            // elsewhere, catching this NPE here and returning is always safe.
            return createTransferResult(n, in, leftWithOffset);
          }

          Subsequence subsequence = Subsequence.getSubsequenceFromReceiver(je, atypeFactory);

          if (subsequence != null) {
            String from = subsequence.from;
            String to = subsequence.to;
            String a = subsequence.array;

            JavaExpression leftOp = JavaExpression.fromNode(n.getLeftOperand());
            JavaExpression rightOp = JavaExpression.fromNode(n.getRightOperand());

            if (rightOp.toString().equals(from)) {
              LessThanAnnotatedTypeFactory lessThanAtypeFactory =
                  atypeFactory.getLessThanAnnotatedTypeFactory();
              AnnotationMirror lessThanType =
                  lessThanAtypeFactory
                      .getAnnotatedType(n.getLeftOperand().getTree())
                      .getPrimaryAnnotation(LessThan.class);

              if (lessThanType != null && lessThanAtypeFactory.isLessThan(lessThanType, to)) {
                UBQualifier ltlA = UBQualifier.createUBQualifier(a, "0");
                leftWithOffset = leftWithOffset.combineFacts(ltlA);
              } else if (leftOp.toString().equals(to)
                  || (lessThanType != null
                      && lessThanAtypeFactory.isLessThanOrEqual(lessThanType, to))) {
                // It's necessary to check if leftOp == to because LessThan doesn't
                // infer that things are less than or equal to themselves.
                UBQualifier ltelA = UBQualifier.createUBQualifier(a, "-1");
                leftWithOffset = leftWithOffset.combineFacts(ltelA);
              }
            }
          }
        }
      }
    }
    return createTransferResult(n, in, leftWithOffset);
  }

  /**
   * {@inheritDoc}
   *
   * <p>If the operand is a subtraction whose narrowed result might wrap around, as in {@code --c}
   * for a {@code char c}, then the result is {@code @UpperBoundUnknown}.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitNarrowingConversion(
      NarrowingConversionNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitNarrowingConversion(n, in);
    if (narrowedSubtractionMightWrap(n, atypeFactory.getValueAnnotatedTypeFactory())) {
      result.setResultValue(
          analysis.createSingleAnnotationValue(atypeFactory.UNKNOWN, n.getType()));
    }
    return result;
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation also uses the Lower Bound Checker.
   */
  @Override
  protected @Nullable Long getMinValue(Node node, ValueAnnotatedTypeFactory valueFactory) {
    Long valueMin = super.getMinValue(node, valueFactory);
    Long lowerBoundMin =
        atypeFactory.hasLowerBoundTypeByClass(node, Positive.class)
            ? Long.valueOf(1)
            : atypeFactory.hasLowerBoundTypeByClass(node, NonNegative.class)
                ? Long.valueOf(0)
                : null;
    if (valueMin == null) {
      return lowerBoundMin;
    } else if (lowerBoundMin == null) {
      return valueMin;
    } else {
      return Math.max(valueMin, lowerBoundMin);
    }
  }

  /**
   * Computes a type of a sequence length access. This is case 18.
   *
   * @param n sequence length access node
   */
  private @Nullable TransferResult<CFValue, CFStore> visitLengthAccess(
      Node n, TransferInput<CFValue, CFStore> in, JavaExpression sequenceJe, Tree sequenceTree) {
    if (sequenceTree == null) {
      return null;
    }
    // Look up the SameLen type of the sequence.
    AnnotationMirror sameLenAnno = atypeFactory.sameLenAnnotationFromTree(sequenceTree);
    List<String> sameLenSequences;
    if (sameLenAnno == null) {
      sameLenSequences = Collections.singletonList(sequenceJe.toString());
    } else {
      sameLenSequences =
          AnnotationUtils.getElementValueArray(
              sameLenAnno, atypeFactory.sameLenValueElement, String.class);
      String sequenceString = sequenceJe.toString();
      if (!sameLenSequences.contains(sequenceString)) {
        sameLenSequences.add(sequenceString);
      }
    }

    List<String> offsets = Collections.nCopies(sameLenSequences.size(), "-1");

    if (CFAbstractStore.canInsertJavaExpression(sequenceJe)) {
      UBQualifier qualifier = UBQualifier.createUBQualifier(sameLenSequences, offsets);
      UBQualifier previous = getUBQualifier(n, in);
      return createTransferResult(n, in, qualifier.combineFacts(previous));
    }

    return null;
  }

  /**
   * If n is an array length field access, then the type of a.length combines @LTEqLengthOf("a") and
   * the value of a.length in the store, as {@link UBQualifier#combineFacts} does. This is case 19.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitFieldAccess(
      FieldAccessNode n, TransferInput<CFValue, CFStore> in) {
    if (NodeUtils.isArrayLengthFieldAccess(n)) {
      FieldAccess arrayLength = (FieldAccess) JavaExpression.fromNodeFieldAccess(n);
      JavaExpression arrayJe = arrayLength.getReceiver();
      Tree arrayTree = n.getReceiver().getTree();
      TransferResult<CFValue, CFStore> result = visitLengthAccess(n, in, arrayJe, arrayTree);
      if (result != null) {
        return result;
      }
    }
    return super.visitFieldAccess(n, in);
  }

  /**
   * If n is a String.length() method invocation, then the type of s.length()
   * combines @LTEqLengthOf("s") and the value of s.length() in the store, as {@link
   * UBQualifier#combineFacts} does. This is case 20.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitMethodInvocation(
      MethodInvocationNode n, TransferInput<CFValue, CFStore> in) {

    if (atypeFactory.getMethodIdentifier().isLengthOfMethodInvocation(n)) {
      JavaExpression stringLength = JavaExpression.fromNode(n);
      if (stringLength instanceof MethodCall mc2) {
        JavaExpression receiverJe = mc2.getReceiver();
        Tree receiverTree = n.getTarget().getReceiver().getTree();
        // receiverTree is null when the receiver is implicit "this".
        if (receiverTree != null) {
          TransferResult<CFValue, CFStore> result =
              visitLengthAccess(n, in, receiverJe, receiverTree);
          if (result != null) {
            return result;
          }
        }
      }
    }
    return super.visitMethodInvocation(n, in);
  }

  /**
   * {@inheritDoc}
   *
   * <p>For {@code String.startsWith(String)} and {@code String.endsWith(String)}, refine the type
   * of argument.length() to be {@code @LTEqLengthOf(receiver)} in the then-branch.
   *
   * <p>When {@code receiver.startsWith(argument)} evaluates to true, we know that {@code
   * receiver.length() >= argument.length()}. This means {@code argument.length()} is a valid index
   * for {@code receiver.substring()}. This method makes that refinement only if each evaluation of
   * {@code receiver} yields an equal string (see {@link #hasDeterministicValue}) and {@code
   * argument} is deterministic.
   */
  @Override
  protected void processConditionalPostconditions(
      MethodInvocationNode n,
      ExecutableElement methodElement,
      ExpressionTree tree,
      CFStore thenStore,
      CFStore elseStore) {

    super.processConditionalPostconditions(n, methodElement, tree, thenStore, elseStore);

    // For String.startsWith(String) and String.endsWith(String), refine the type of
    // argument.length() to be @LTEqLengthOf(receiver) in the then-branch.
    if (methodElement.equals(startsWithMethod) || methodElement.equals(endsWithMethod)) {

      Node receiverNode = n.getTarget().getReceiver();
      Node argumentNode = n.getArgument(0);

      JavaExpression receiverExpr = JavaExpression.fromNode(receiverNode);
      JavaExpression argumentExpr = JavaExpression.fromNode(argumentNode);

      // The refinement names the receiver and the argument, so it is valid only if each evaluation
      // of the receiver yields a string of the same length, and likewise for the argument.  For
      // example, two calls to `next()` might return strings of different lengths.
      if (!receiverExpr.containsUnknown()
          && !argumentExpr.containsUnknown()
          && hasDeterministicValue(receiverExpr)
          && argumentExpr.isDeterministic(atypeFactory)) {
        // Create @LTEqLengthOf(receiver).
        // LTLengthOf with offset=0 means "< length", so offset=-1 means "<= length".
        String receiverString = receiverExpr.toString();
        LessThanLengthOf lteqReceiver =
            (LessThanLengthOf) UBQualifier.createUBQualifier(receiverString, "-1");

        // Create a MethodCall expression for argument.length().
        MethodCall argLengthExpr =
            new MethodCall(intTM, stringLengthMethod, argumentExpr, Collections.emptyList());

        // Insert the refined type into thenStore when the expression is insertable.
        if (CFAbstractStore.canInsertJavaExpression(argLengthExpr)) {
          AnnotationMirror anno = atypeFactory.convertUBQualifierToAnnotation(lteqReceiver);
          thenStore.insertValue(argLengthExpr, anno);
        }
      }
    }
  }

  /**
   * Returns true if each evaluation of {@code expr} yields an equal value, though not necessarily
   * the same object. For example, each evaluation of {@code s.trim()} yields an equal string, but
   * {@code s.trim()} is not deterministic, because {@code trim()} can return a new string each
   * time. This method is conservative: it returns false for some expressions that do yield equal
   * values.
   *
   * @param expr an expression
   * @return true if each evaluation of {@code expr} yields an equal value; false if it might not
   */
  private boolean hasDeterministicValue(JavaExpression expr) {
    // A statically executable method computes its result from the values of its receiver and
    // arguments.  A deterministic method might depend on the identity of its receiver and
    // arguments, so this method does not recurse into the call of a deterministic method.
    if (expr instanceof MethodCall methodCall
        && atypeFactory.getDeclAnnotation(methodCall.getElement(), StaticallyExecutable.class)
            != null) {
      return hasDeterministicValue(methodCall.getReceiver())
          && methodCall.getArguments().stream().allMatch(this::hasDeterministicValue);
    }
    return expr.isDeterministic(atypeFactory);
  }

  /**
   * Returns the UBQualifier for a node, with additional refinement useful specifically for integer
   * addition, based on the information from subcheckers of the Index Checker.
   *
   * @param n the node
   * @param in dataflow analysis transfer input
   * @return the UBQualifier for {@code n}
   */
  private UBQualifier getUBQualifierForAddition(Node n, TransferInput<CFValue, CFStore> in) {

    // The method combines the qualifier returned by getUBQualifier with a qualifier created
    // from a SubstringIndexFor annotation, if such annotation is present and the index is known
    // to be non-negative.

    UBQualifier ubQualifier = getUBQualifier(n, in);
    Tree nodeTree = n.getTree();
    // Annotation from the Substring Index hierarchy
    AnnotatedTypeMirror substringIndexType =
        atypeFactory.getSubstringIndexAnnotatedTypeFactory().getAnnotatedType(nodeTree);
    AnnotationMirror substringIndexAnno =
        substringIndexType.getPrimaryAnnotation(SubstringIndexFor.class);
    // Annotation from the Lower bound hierarchy
    AnnotatedTypeMirror lowerBoundType =
        atypeFactory.getLowerBoundAnnotatedTypeFactory().getAnnotatedType(nodeTree);
    // If the index has an SubstringIndexFor annotation and at the same time is non-negative,
    // convert the SubstringIndexFor annotation to a upper bound qualifier.
    if (substringIndexAnno != null
        && (lowerBoundType.hasPrimaryAnnotation(NonNegative.class)
            || lowerBoundType.hasPrimaryAnnotation(Positive.class))) {
      UBQualifier substringIndexQualifier =
          UBQualifier.createUBQualifier(
              substringIndexAnno, (UpperBoundChecker) atypeFactory.getChecker());
      ubQualifier = ubQualifier.combineFacts(substringIndexQualifier);
    }
    return ubQualifier;
  }

  /**
   * Inserts {@code qual} into {@code store} as the qualifier of {@code expr}. The store usually
   * keeps the more specific of {@code qual} and the qualifier that it already has for {@code expr},
   * and it keeps the qualifier that it already has if the two are incomparable.
   *
   * <p>However, if the qualifier that the store has is a {@link LessThanLengthOf}, then this method
   * combines it with {@code qual}. Otherwise, the store would discard {@code qual} if the two are
   * incomparable, as {@code @LTLengthOf("b")} and {@code @LTEqLengthOf("a")} are.
   *
   * <p>Also, if the qualifier that the store has is a literal qualifier and {@code qual} is a
   * {@link LessThanLengthOf} or polymorphic qualifier that is not its supertype, as {@link
   * UBQualifier#combineFacts} can return, then this method replaces the literal qualifier by {@code
   * qual}. Otherwise, the store would keep the literal qualifier. Then, the least upper bound of
   * the literal qualifier and the {@link LessThanLengthOf} qualifier at a later merge point, such
   * as the head of a loop that starts at the literal, would be {@code @UpperBoundUnknown}. Also, an
   * expression that equals a {@code @PolyUpperBound} expression would not be polymorphic. The
   * Constant Value Checker retains the exact value.
   *
   * @param store a store, which this method side-effects
   * @param expr an expression whose qualifier to set
   * @param qual the refined qualifier of {@code expr}
   */
  private void insertRefinedQualifier(CFStore store, JavaExpression expr, UBQualifier qual) {
    AnnotationMirror anno = atypeFactory.convertUBQualifierToAnnotation(qual);
    if ((qual.isLessThanLengthQualifier() || qual.isPoly())
        && CFAbstractStore.canInsertJavaExpression(expr)) {
      UBQualifier oldQual =
          getUBQualifier(analysis.getTypeFactory().getQualifierHierarchy(), store.getValue(expr));
      if (oldQual.isLiteral() && !oldQual.isSubtype(qual)) {
        store.replaceValue(expr, anno);
        return;
      }
      if (oldQual.isLessThanLengthQualifier()) {
        anno = atypeFactory.convertUBQualifierToAnnotation(oldQual.combineFacts(qual));
      }
    }
    store.insertValue(expr, anno);
  }

  /**
   * Returns the UBQualifier for node. It does this by finding a {@link CFValue} for node. First it
   * checks the store in the transfer input. If one isn't there, the analysis is checked. If the
   * UNKNOWN qualifier is returned, then the AnnotatedTypeMirror from the type factory is used.
   *
   * @param n node
   * @param in transfer input
   * @return the UBQualifier for node
   */
  private UBQualifier getUBQualifier(Node n, TransferInput<CFValue, CFStore> in) {
    QualifierHierarchy hierarchy = analysis.getTypeFactory().getQualifierHierarchy();
    JavaExpression je = JavaExpression.fromNode(n);
    CFValue value = null;
    if (CFAbstractStore.canInsertJavaExpression(je)) {
      value = in.getRegularStore().getValue(je);
    }
    if (value == null) {
      value = analysis.getValue(n);
    }
    UBQualifier qualifier = getUBQualifier(hierarchy, value);
    Tree tree = n.getTree();
    if (qualifier.isUnknown() && tree != null) {
      // The qualifier from the store or analysis might be UNKNOWN if there was some error.
      // For example,
      //   @LTLength("a") int i = 4;  // error
      // The type of i in the store is @UpperBoundUnknown, but the type of i as computed by
      // the type factory is @LTLength("a"), so use that type.
      CFValue valueFromFactory = getValueFromFactory(tree, n);
      qualifier = getUBQualifier(hierarchy, valueFromFactory);
    }
    return qualifier;
  }

  /**
   * Returns the upper bound qualifier of {@code value}, or {@link
   * UpperBoundUnknownQualifier#UNKNOWN} if {@code value} is null or has no annotation in the Upper
   * Bound hierarchy.
   *
   * @param hierarchy the qualifier hierarchy of the Upper Bound Checker
   * @param value an abstract value, or null
   * @return the upper bound qualifier of {@code value}
   */
  private UBQualifier getUBQualifier(QualifierHierarchy hierarchy, @Nullable CFValue value) {
    if (value == null) {
      return UpperBoundUnknownQualifier.UNKNOWN;
    }
    AnnotationMirrorSet set = value.getAnnotations();
    AnnotationMirror anno = hierarchy.findAnnotationInHierarchy(set, atypeFactory.UNKNOWN);
    if (anno == null) {
      return UpperBoundUnknownQualifier.UNKNOWN;
    }
    return UBQualifier.createUBQualifier(anno, (UpperBoundChecker) atypeFactory.getChecker());
  }

  private TransferResult<CFValue, CFStore> createTransferResult(
      Node n, TransferInput<CFValue, CFStore> in, UBQualifier qualifier) {
    AnnotationMirror newAnno = atypeFactory.convertUBQualifierToAnnotation(qualifier);
    return createTransferResult(newAnno, n.getType(), in);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitCase(
      CaseNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitCase(n, in);
    // Refines subtrahend in the switch expression
    // TODO: This cannot be done in strengthenAnnotationOfEqualTo, because that does not provide
    // transfer input.
    List<Node> caseNodes = n.getCaseOperands();
    // For a case with several labels, as in `case 0, 1`, the then store holds if any label matches.
    // Refining it by each label would combine the refinements as if every label matched.
    if (caseNodes.size() != 1) {
      return result;
    }
    AssignmentNode assign = n.getSwitchOperand();
    Node switchNode = assign.getExpression();
    Node caseNode = caseNodes.get(0);
    refineSubtrahendWithOffset(
        switchNode,
        caseNode,
        false,
        in,
        result.getThenStore(),
        mightNameVariableAssignedIn(switchNode, caseNode));
    return result;
  }

  @Override
  public TransferResult<CFValue, CFStore> visitIntegerLiteral(
      IntegerLiteralNode n, TransferInput<CFValue, CFStore> pi) {
    TransferResult<CFValue, CFStore> result = super.visitIntegerLiteral(n, pi);

    int intValue = n.getValue();
    AnnotationMirror newAnno;
    switch (intValue) {
      case 0 -> newAnno = atypeFactory.ZERO;
      case -1 -> newAnno = atypeFactory.NEGATIVEONE;
      default -> {
        return result;
      }
    }
    CFValue c = new CFValue(analysis, AnnotationMirrorSet.singleton(newAnno), intTM);
    return new RegularTransferResult<>(c, result.getRegularStore());
  }
}
