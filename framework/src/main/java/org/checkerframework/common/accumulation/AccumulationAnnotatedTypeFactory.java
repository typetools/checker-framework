package org.checkerframework.common.accumulation;

import com.github.javaparser.ParseProblemException;
import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.Elements;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.accumulation.AccumulationChecker.AliasAnalysis;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.returnsreceiver.ReturnsReceiverAnnotatedTypeFactory;
import org.checkerframework.common.returnsreceiver.ReturnsReceiverChecker;
import org.checkerframework.common.returnsreceiver.qual.This;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.FormalParameter;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.DefaultTypeHierarchy;
import org.checkerframework.framework.type.ElementQualifierHierarchy;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.TypeHierarchy;
import org.checkerframework.framework.type.treeannotator.ListTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.Contract;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeSystemError;
import org.checkerframework.javacutil.TypesUtils;
import org.checkerframework.javacutil.UserError;
import org.plumelib.util.CollectionsP;

/**
 * An annotated type factory for an accumulation checker.
 *
 * <p>New accumulation checkers should extend this class and implement a constructor, which should
 * take a {@link BaseTypeChecker} and call both the constructor defined in this class and {@link
 * #postInit()}.
 */
public abstract class AccumulationAnnotatedTypeFactory
    extends GenericAnnotatedTypeFactory<
        AccumulationValue, AccumulationStore, AccumulationTransfer, AccumulationAnalysis> {

  /** The typechecker associated with this factory. */
  public final AccumulationChecker accumulationChecker;

  /**
   * The canonical top annotation for this accumulation checker: an instance of the accumulator
   * annotation with no arguments.
   */
  public final AnnotationMirror top;

  /** The canonical bottom annotation for this accumulation checker. */
  public final AnnotationMirror bottom;

  /**
   * The annotation that accumulates things in this accumulation checker. Must be an annotation with
   * exactly one field named "value" whose type is a String array.
   */
  private final Class<? extends Annotation> accumulator;

  /**
   * The predicate annotation for this accumulation analysis, or null if predicates are not
   * supported. A predicate annotation must have a single element named "value" of type String.
   */
  private final @MonotonicNonNull Class<? extends Annotation> predicate;

  /**
   * Creates an annotated type factory for an accumulation checker.
   *
   * @param checker the checker
   * @param accumulator the accumulator type in the hierarchy. Must be an annotation with a single
   *     argument named "value" whose type is a String array.
   * @param bottom the bottom type in the hierarchy, which must be a subtype of {@code accumulator}.
   *     The bottom type should be an annotation with no arguments.
   * @param predicate the predicate annotation. Either null (if predicates are not supported), or an
   *     annotation with a single element named "value" whose type is a String.
   */
  @SuppressWarnings("this-escape")
  protected AccumulationAnnotatedTypeFactory(
      BaseTypeChecker checker,
      Class<? extends Annotation> accumulator,
      Class<? extends Annotation> bottom,
      @Nullable Class<? extends Annotation> predicate) {
    super(checker);
    if (!(checker instanceof AccumulationChecker ac)) {
      throw new TypeSystemError(
          "AccumulationAnnotatedTypeFactory cannot be used with a checker "
              + "class that is not a subtype of AccumulationChecker. Found class: "
              + checker.getClass());
    }
    this.accumulationChecker = ac;

    this.accumulator = accumulator;
    // Check that the requirements of the accumulator are met.
    Method[] accDeclaredMethods = accumulator.getDeclaredMethods();
    if (accDeclaredMethods.length != 1) {
      rejectMalformedAccumulator("have exactly one element");
    }

    Method accValue = accDeclaredMethods[0];
    if (accValue.getName() != "value") { // interned
      rejectMalformedAccumulator("name its element \"value\"");
    }
    if (!accValue.getReturnType().isInstance(new String[0])) {
      rejectMalformedAccumulator("have an element of type String[]");
    }
    if (accValue.getDefaultValue() == null || ((String[]) accValue.getDefaultValue()).length != 0) {
      rejectMalformedAccumulator("have the empty String array {} as its default value");
    }

    this.predicate = predicate;
    // If there is a predicate annotation, check that its requirements are met.
    if (predicate != null) {
      Method[] predDeclaredMethods = predicate.getDeclaredMethods();
      if (predDeclaredMethods.length != 1) {
        rejectMalformedPredicate("have exactly one element");
      }
      Method predValue = predDeclaredMethods[0];
      if (predValue.getName() != "value") { // interned
        rejectMalformedPredicate("name its element \"value\"");
      }
      if (!predValue.getReturnType().isInstance("")) {
        rejectMalformedPredicate("have an element of type String");
      }
    }

    this.bottom = AnnotationBuilder.fromClass(elements, bottom);
    this.top = createAccumulatorAnnotation(Collections.emptyList());

    // Every subclass must call postInit!  This does not do so.
  }

  /**
   * Creates an annotated type factory for an accumulation checker.
   *
   * @param checker the checker
   * @param accumulator the accumulator type in the hierarchy. Must be an annotation with a single
   *     argument named "value" whose type is a String array.
   * @param bottom the bottom type in the hierarchy, which must be a subtype of {@code accumulator}.
   *     The bottom type should be an annotation with no arguments.
   */
  protected AccumulationAnnotatedTypeFactory(
      BaseTypeChecker checker,
      Class<? extends Annotation> accumulator,
      Class<? extends Annotation> bottom) {
    this(checker, accumulator, bottom, null);
  }

  /**
   * Common error message for malformed accumulator annotation.
   *
   * @param missing what is missing from the accumulator, suitable for use in this string to replace
   *     $MISSING$: "The accumulator annotation Foo must $MISSING$."
   */
  private void rejectMalformedAccumulator(String missing) {
    rejectMalformedAnno("accumulator", accumulator, missing);
  }

  /**
   * Common error message for malformed predicate annotation.
   *
   * @param missing what is missing from the predicate, suitable for use in this string to replace
   *     $MISSING$: "The predicate annotation Foo must $MISSING$."
   */
  private void rejectMalformedPredicate(String missing) {
    rejectMalformedAnno("predicate", predicate, missing);
  }

  /**
   * Common error message implementation. Call rejectMalformedAccumulator or
   * rejectMalformedPredicate as appropriate, rather than this method directly.
   *
   * @param annoTypeName the display name for the type of malformed annotation, such as
   *     "accumulator"
   * @param anno the malformed annotation
   * @param missing what is missing from the annotation, suitable for use in this string to replace
   *     $MISSING$: "The accumulator annotation Foo must $MISSING$."
   */
  private void rejectMalformedAnno(
      String annoTypeName, Class<? extends Annotation> anno, String missing) {
    throw new BugInCF("The " + annoTypeName + " annotation " + anno + " must " + missing + ".");
  }

  /**
   * Creates a new instance of the accumulator annotation that contains the elements of {@code
   * values}.
   *
   * @param values the arguments to the annotation. The values can contain duplicates and can be in
   *     any order.
   * @return an annotation mirror representing the accumulator annotation with {@code values}'s
   *     arguments; this is top if {@code values} is empty
   */
  public AnnotationMirror createAccumulatorAnnotation(List<String> values) {
    AnnotationBuilder builder = new AnnotationBuilder(processingEnv, accumulator);
    builder.setValue("value", CollectionsP.withoutDuplicatesSorted(values));
    return builder.build();
  }

  /**
   * Creates a new instance of the accumulator annotation that contains exactly one value.
   *
   * @param value the argument to the annotation
   * @return an annotation mirror representing the accumulator annotation with {@code value} as its
   *     argument
   */
  public AnnotationMirror createAccumulatorAnnotation(String value) {
    AnnotationBuilder builder = new AnnotationBuilder(processingEnv, accumulator);
    builder.setValue("value", Collections.singletonList(value));
    return builder.build();
  }

  /**
   * Returns true if the return type of the given method invocation tree has an @This annotation
   * from the Returns Receiver Checker.
   *
   * @param tree a method invocation tree
   * @return true if the method being invoked returns its receiver
   */
  public boolean returnsThis(MethodInvocationTree tree) {
    if (!accumulationChecker.isEnabled(AliasAnalysis.RETURNS_RECEIVER)) {
      return false;
    }
    // Must call `getTypeFactoryOfSubchecker` each time, not store and reuse.
    ReturnsReceiverAnnotatedTypeFactory rrATF =
        getTypeFactoryOfSubchecker(ReturnsReceiverChecker.class);
    ExecutableElement methodEle = TreeUtils.elementFromUse(tree);
    AnnotatedExecutableType methodAtm = rrATF.getAnnotatedType(methodEle);
    AnnotatedTypeMirror rrType = methodAtm.getReturnType();
    return rrType != null && rrType.hasPrimaryAnnotation(This.class);
  }

  /**
   * Returns true if the given annotation is an accumulator annotation. Returns false if the
   * argument is {@link #bottom}.
   *
   * @param anm an annotation mirror
   * @return true if the annotation mirror is an instance of this factory's accumulator annotation
   */
  public boolean isAccumulatorAnnotation(AnnotationMirror anm) {
    return areSameByClass(anm, accumulator);
  }

  /**
   * Returns an annotation that describes the receiver of {@code tree} after the invocation, given
   * the annotation that describes it before the invocation. This matters for a predicate, which
   * might not hold after the invocation accumulates values into the receiver.
   *
   * <p>If {@code receiverAnno} is a predicate, it already accounts for the accumulations that this
   * class knows about: those that the arguments might perform, and those that the invoked method's
   * declared return type and postconditions guarantee.
   *
   * <p>This method is also applied to the declared return type of the invoked method, which the
   * method's body satisfies before the invocation itself is accumulated into the returned value.
   *
   * <p>This implementation returns {@code receiverAnno}, because this class does not know what an
   * invocation itself accumulates. Subclasses can override it.
   *
   * @param tree an invocation of a method that returns its receiver
   * @param receiverAnno the annotation on the receiver of {@code tree} before the invocation
   * @return the annotation on the receiver of {@code tree} after the invocation
   */
  protected AnnotationMirror receiverAnnotationAfterInvocation(
      MethodInvocationTree tree, AnnotationMirror receiverAnno) {
    return receiverAnno;
  }

  /**
   * Given an annotation that describes the receiver of {@code tree} before the evaluation of its
   * arguments, returns an annotation that also accounts for the accumulations that this class knows
   * might happen during the evaluation of the arguments and during the invocation. It does not
   * account for the accumulation of the invoked method itself, which {@link
   * #receiverAnnotationAfterInvocation} does.
   *
   * <ul>
   *   <li>If an argument might invoke a method, then the argument might accumulate values into the
   *       receiver. In that case, the result does not retain what the predicate says about values
   *       not having been accumulated.
   *   <li>The values in the declared return type of the invoked method, if it is an accumulator,
   *       and the values that postconditions of the invoked method accumulate into the receiver
   *       have been accumulated into the receiver during the invocation. A postcondition applies to
   *       the receiver if its expression is {@code this} (possibly parenthesized), {@code super},
   *       or a formal parameter whose argument is the same expression as the receiver, provided
   *       that evaluating the receiver and the earlier arguments cannot change the value of that
   *       expression.
   *   <li>If the declared return type of the invoked method is a predicate, or if a postcondition
   *       whose annotation is a predicate might apply to the receiver, then the invocation might
   *       have accumulated values that this class cannot determine. In that case, too, the result
   *       does not retain what the predicate says about values not having been accumulated. The
   *       values that a predicate return type requires have been accumulated into the receiver.
   * </ul>
   *
   * @param tree an invocation of a method that returns its receiver
   * @param receiverTree the receiver of {@code tree}
   * @param receiverAnno the annotation on the receiver of {@code tree} before the evaluation of the
   *     arguments
   * @param returnAnno the declared annotation on the return type of the invoked method, or null if
   *     there is none
   * @return {@code receiverAnno} if it is not a predicate; otherwise, a predicate that describes
   *     the receiver after the arguments' and the invoked method's known accumulations
   */
  private AnnotationMirror accountForKnownEffectsOfInvocation(
      MethodInvocationTree tree,
      ExpressionTree receiverTree,
      AnnotationMirror receiverAnno,
      @Nullable AnnotationMirror returnAnno) {
    if (!isPredicate(receiverAnno)) {
      return receiverAnno;
    }
    boolean mightAccumulateUnknown = mightInvokeMethod(tree.getArguments());
    Set<String> accumulated = new LinkedHashSet<>();
    if (returnAnno != null) {
      if (isAccumulatorAnnotation(returnAnno)) {
        accumulated.addAll(getAccumulatedValues(returnAnno));
      } else if (isPredicate(returnAnno)) {
        // The invocation might have accumulated values that the predicate does not determine.
        mightAccumulateUnknown = true;
        // The values that the predicate requires have been accumulated.
        accumulated.addAll(requiredNames(returnAnno));
      }
    }
    ExecutableElement methodElt = TreeUtils.elementFromUse(tree);
    for (Contract.Postcondition postcondition :
        getContractsFromMethod().getPostconditions(methodElt)) {
      AnnotationMirror anno = postcondition.annotation;
      boolean isAccumulator = isAccumulatorAnnotation(anno);
      if (!isAccumulator && !isPredicate(anno)) {
        continue;
      }
      Boolean appliesToReceiver =
          postconditionAppliesToReceiver(postcondition.expressionString, tree, receiverTree);
      if (Boolean.FALSE.equals(appliesToReceiver)) {
        continue;
      }
      if (isAccumulator && appliesToReceiver != null) {
        accumulated.addAll(getAccumulatedValues(anno));
      } else {
        // The postcondition might accumulate values into the receiver that are not known.
        mightAccumulateUnknown = true;
      }
    }
    AnnotationMirror result =
        mightAccumulateUnknown ? forgetNegativeFacts(receiverAnno) : receiverAnno;
    return accumulateIntoPredicate(result, accumulated);
  }

  /**
   * Returns whether a postcondition of the method that {@code tree} invokes applies to the receiver
   * of {@code tree}. It does if the postcondition's expression is {@code this} (but not a qualified
   * {@code Outer.this} that denotes an enclosing instance), {@code super}, or a formal parameter
   * whose argument is the same expression as the receiver. In the last case, the answer is unknown
   * if the expression is not deterministic or if evaluating the receiver or an earlier argument
   * might change its value, as in {@code r.touch(r = s, r)} or {@code arr[i++].touch(arr[i++])}. It
   * is also unknown if the receiver or the argument contains an expression that {@link
   * JavaExpression} cannot represent, as in {@code r.touch(b ? r : s)}. A cast of the receiver or
   * of the argument is ignored, because it does not change which object the expression denotes. The
   * expressions {@code this} and {@code Outer.this} are not the same.
   *
   * @param expressionString the expression of a postcondition of the method that {@code tree}
   *     invokes
   * @param tree a method invocation
   * @param receiverTree the receiver of {@code tree}
   * @return true if the postcondition applies to the receiver, false if it does not, and null if it
   *     is not known whether it does
   */
  private @Nullable Boolean postconditionAppliesToReceiver(
      String expressionString, MethodInvocationTree tree, ExpressionTree receiverTree) {
    ExecutableElement methodElt = TreeUtils.elementFromUse(tree);
    JavaExpression expr;
    try {
      expr = StringToJavaExpression.atMethodDecl(expressionString, methodElt, checker);
    } catch (JavaExpressionParseException e) {
      return null;
    }
    if (expr instanceof ThisReference) {
      // A qualified "Outer.this" in an inner class denotes the enclosing instance, not the
      // receiver.
      return types.isSameType(
          types.erasure(expr.getType()), types.erasure(methodElt.getEnclosingElement().asType()));
    }
    if (expr instanceof SuperReference) {
      // `super` denotes the same object as `this`.
      return true;
    }
    if (expr instanceof FormalParameter formal) {
      int index = formal.getIndex() - 1;
      if (methodElt.isVarArgs() && index >= methodElt.getParameters().size() - 1) {
        // The receiver might be one of the varargs arguments.
        return null;
      }
      List<? extends ExpressionTree> args = tree.getArguments();
      if (index < 0 || index >= args.size()) {
        return null;
      }
      JavaExpression receiverExpr =
          JavaExpression.fromTree(TreeUtils.withoutParensOrReferenceCasts(receiverTree));
      JavaExpression argExpr =
          JavaExpression.fromTree(TreeUtils.withoutParensOrReferenceCasts(args.get(index)));
      if (receiverExpr.containsUnknown() || argExpr.containsUnknown()) {
        return null;
      }
      if (!receiverExpr.syntacticEquals(argExpr)) {
        return false;
      }
      // syntacticEquals does not distinguish `this` from `Outer.this`, so compare the types of
      // corresponding `this` references, as in `pick(this, this).touch(pick(this, Outer.this))`.
      // The expressions are syntactically equal, so the lists have the same length.
      List<ThisReference> receiverThises = thisReferences(receiverExpr);
      List<ThisReference> argThises = thisReferences(argExpr);
      for (int i = 0; i < receiverThises.size(); i++) {
        if (!types.isSameType(
            types.erasure(receiverThises.get(i).getType()),
            types.erasure(argThises.get(i).getType()))) {
          // If each expression is itself a (possibly qualified) `this`, then they denote different
          // enclosing instances.  Otherwise, it is not known whether they do, because the type of
          // the implicit `this` in a field access `f` is the class that declares `f`.
          return receiverExpr instanceof ThisReference ? false : null;
        }
      }
      // The receiver is evaluated before the arguments.  The two expressions denote the same
      // object only if evaluating the receiver and the earlier arguments cannot change what the
      // expression denotes, as in `r.touch(r = s, r)` or `arr[i++].touch(arr[i++])`.
      if (!receiverExpr.isDeterministic(this)
          || mightChangeValueOf(receiverExpr, Collections.singletonList(receiverTree))
          || mightChangeValueOf(receiverExpr, args.subList(0, index))) {
        return null;
      }
      return true;
    }
    return false;
  }

  /**
   * Returns the (possibly qualified) {@code this} references in {@code expr}, in order.
   *
   * @param expr an expression
   * @return the {@code this} references in {@code expr}
   */
  private static List<ThisReference> thisReferences(JavaExpression expr) {
    List<ThisReference> result = new ArrayList<>();
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitThisReference(ThisReference thisExpr, Void unused) {
        result.add(thisExpr);
        return super.visitThisReference(thisExpr, unused);
      }
    }.scan(expr, null);
    return result;
  }

  /**
   * Returns true if evaluating any of the given expressions might change the value of {@code expr},
   * that is, which object {@code expr} denotes. For example, evaluating {@code r = s} changes the
   * value of {@code r}, and evaluating a method invocation might change the value of a non-final
   * field. The bodies of lambda expressions are not evaluated when the lambda expression is.
   *
   * @param expr an expression
   * @param trees expressions that are evaluated
   * @return true if evaluating any of {@code trees} might change the value of {@code expr}
   */
  /*package-private*/ boolean mightChangeValueOf(
      JavaExpression expr, List<? extends ExpressionTree> trees) {
    return mightChangeValueOf(expr, trees, true);
  }

  /**
   * Returns true if any of the given expressions contains an assignment, a compound assignment, an
   * increment, or a decrement that might change the value of {@code expr}, that is, which object
   * {@code expr} denotes. Unlike {@link #mightChangeValueOf(JavaExpression, List)}, this method
   * ignores the possibility that a method or constructor invocation changes the value of a field.
   * For example, it returns true for {@code r = s}, but it returns false for {@code h.f.a()} even
   * if {@code expr} is {@code h.f}. It also returns false for {@code r = r}, which does not change
   * the value of {@code r}.
   *
   * @param expr an expression
   * @param trees expressions that are evaluated
   * @return true if an assignment in {@code trees} might change the value of {@code expr}
   */
  /*package-private*/ boolean mightAssignTo(
      JavaExpression expr, List<? extends ExpressionTree> trees) {
    return mightChangeValueOf(expr, trees, false);
  }

  /**
   * Returns true if evaluating any of the given expressions might change the value of {@code expr}.
   *
   * @param expr an expression
   * @param trees expressions that are evaluated
   * @param includeInvocations true if a method or constructor invocation that might change the
   *     value of a field counts as changing the value of {@code expr}
   * @return true if evaluating any of {@code trees} might change the value of {@code expr}
   */
  private boolean mightChangeValueOf(
      JavaExpression expr, List<? extends ExpressionTree> trees, boolean includeInvocations) {
    AssignmentScanner scanner = new AssignmentScanner(expr, includeInvocations);
    for (ExpressionTree tree : trees) {
      if (Boolean.TRUE.equals(scanner.scan(tree, null))) {
        return true;
      }
    }
    return false;
  }

  /**
   * A scanner that returns true if evaluating a tree might change the value of a given expression.
   * The bodies of lambda expressions are not evaluated when the lambda expression is.
   */
  private class AssignmentScanner extends TreeScanner<Boolean, Void> {
    /** The expression whose value might change. */
    private final JavaExpression expr;

    /**
     * True if a method or constructor invocation that might change the value of a field counts as
     * changing the value of {@link #expr}.
     */
    private final boolean includeInvocations;

    /**
     * Creates an AssignmentScanner.
     *
     * @param expr an expression whose value might change
     * @param includeInvocations true if a method or constructor invocation that might change the
     *     value of a field counts as changing the value of {@code expr}
     */
    AssignmentScanner(JavaExpression expr, boolean includeInvocations) {
      this.expr = expr;
      this.includeInvocations = includeInvocations;
    }

    @Override
    public Boolean reduce(@Nullable Boolean r1, @Nullable Boolean r2) {
      return Boolean.TRUE.equals(r1) || Boolean.TRUE.equals(r2);
    }

    /**
     * Returns true if assigning to {@code variable} might change the value of {@link #expr}.
     *
     * @param variable a left-hand side of an assignment, such as {@code r} in {@code r = s}
     * @return true if assigning to {@code variable} might change the value of {@link #expr}
     */
    private boolean assignmentMightChange(ExpressionTree variable) {
      JavaExpression variableExpr = JavaExpression.fromTree(variable);
      if (variableExpr instanceof LocalVariable) {
        return expr.containsSyntacticEqualJavaExpression(variableExpr);
      }
      if (expr.containsOfClass(MethodCall.class)) {
        // The result of a method call might depend on any field or array element, even if the
        // method call has no receiver or arguments that are modifiable, as in a static method
        // that returns the value of a static field.
        return true;
      }
      if (variableExpr instanceof FieldAccess fieldAccess) {
        // The receiver of an access of the same field in expr might be an alias of the receiver of
        // variableExpr.
        return containsAccessOfField(expr, fieldAccess.getField());
      }
      if (variableExpr instanceof ArrayAccess) {
        // An array in expr might be an alias of the array of variableExpr.
        return expr.containsOfClass(ArrayAccess.class);
      }
      return expr.isAssignableByOtherCode();
    }

    /**
     * Returns true if {@code expression} contains an access of {@code field}, on any receiver.
     *
     * @param expression an expression
     * @param field a field
     * @return true if {@code expression} contains an access of {@code field}
     */
    private static boolean containsAccessOfField(JavaExpression expression, VariableElement field) {
      boolean[] found = {false};
      new JavaExpressionScanner<Void>() {
        @Override
        protected Void visitFieldAccess(FieldAccess fieldAccess, Void unused) {
          if (fieldAccess.getField().equals(field)) {
            found[0] = true;
          }
          return super.visitFieldAccess(fieldAccess, unused);
        }
      }.scan(expression, null);
      return found[0];
    }

    /**
     * Returns true if {@code tree} assigns a local variable to itself, as in {@code r = r} or
     * {@code r = (C) r}. Such an assignment does not change which object the variable denotes.
     *
     * @param tree an assignment
     * @return true if {@code tree} assigns a local variable to itself
     */
    private static boolean isSelfAssignmentOfLocal(AssignmentTree tree) {
      JavaExpression variableExpr = JavaExpression.fromTree(tree.getVariable());
      return variableExpr instanceof LocalVariable
          && variableExpr.syntacticEquals(
              JavaExpression.fromTree(
                  TreeUtils.withoutParensOrReferenceCasts(tree.getExpression())));
    }

    /**
     * Returns true if a method or constructor invocation that is not side-effect-free might change
     * the value of {@link #expr}. The result of a method call might depend on any field, even if
     * the method call has no receiver or arguments that are modifiable, as in a static method that
     * returns the value of a static field.
     *
     * @return true if an invocation might change the value of {@link #expr}
     */
    private boolean invocationMightChange() {
      return expr.isAssignableByOtherCode() || expr.containsOfClass(MethodCall.class);
    }

    // The left-hand side of an assignment is scanned, because a subexpression of it, such as an
    // array index, might contain an assignment.  A scan of a leaf, such as a literal, returns null.

    @Override
    public Boolean visitAssignment(AssignmentTree tree, Void p) {
      return (!isSelfAssignmentOfLocal(tree) && assignmentMightChange(tree.getVariable()))
          || reduce(scan(tree.getVariable(), p), scan(tree.getExpression(), p));
    }

    @Override
    public Boolean visitCompoundAssignment(CompoundAssignmentTree tree, Void p) {
      return assignmentMightChange(tree.getVariable())
          || reduce(scan(tree.getVariable(), p), scan(tree.getExpression(), p));
    }

    @Override
    public Boolean visitUnary(UnaryTree tree, Void p) {
      switch (tree.getKind()) {
        case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT -> {
          if (assignmentMightChange(tree.getExpression())) {
            return true;
          }
        }
        default -> {}
      }
      return super.visitUnary(tree, p);
    }

    @Override
    public Boolean visitMethodInvocation(MethodInvocationTree tree, Void p) {
      if (includeInvocations
          && invocationMightChange()
          && !isSideEffectFree(TreeUtils.elementFromUse(tree))) {
        return true;
      }
      return super.visitMethodInvocation(tree, p);
    }

    @Override
    public Boolean visitNewClass(NewClassTree tree, Void p) {
      if (includeInvocations
          && invocationMightChange()
          && !isSideEffectFree(TreeUtils.elementFromUse(tree))) {
        return true;
      }
      if (reduce(scan(tree.getEnclosingExpression(), p), scan(tree.getArguments(), p))) {
        return true;
      }
      // The field initializers and initializer blocks of an anonymous class are evaluated during
      // the construction:  the instance ones always, and the static ones if this is the first
      // construction.  Its methods and other members are not.
      ClassTree body = tree.getClassBody();
      if (body != null) {
        for (Tree member : body.getMembers()) {
          if (member instanceof VariableTree variable) {
            if (Boolean.TRUE.equals(scan(variable.getInitializer(), p))) {
              return true;
            }
          } else if (member instanceof BlockTree block) {
            if (Boolean.TRUE.equals(scan(block, p))) {
              return true;
            }
          }
        }
      }
      return false;
    }

    @Override
    public Boolean visitLambdaExpression(LambdaExpressionTree tree, Void p) {
      return false;
    }

    // A local class declaration, as in an initializer block of an anonymous class, does not
    // evaluate any of its members.  (visitNewClass handles the members of an anonymous class that
    // are evaluated during construction.)
    @Override
    public Boolean visitClass(ClassTree tree, Void p) {
      return false;
    }

    // An annotation, such as one in the type of a cast, is not evaluated.  Its element-value
    // pairs, such as "value = {"a"}", are AssignmentTrees whose left-hand side is an annotation
    // element, not a variable.
    @Override
    public Boolean visitAnnotation(AnnotationTree tree, Void p) {
      return false;
    }
  }

  /**
   * Returns the annotation, in this hierarchy, on the declared type of {@code expr}: the declared
   * type of a variable or field, the declared return type of a method, or the declared component
   * type of an array.
   *
   * @param expr an expression
   * @return the annotation on the declared type of {@code expr}, or null if it is not known or if
   *     the declared type has no primary annotation in this hierarchy
   */
  /*package-private*/ @Nullable AnnotationMirror declaredAnnotation(JavaExpression expr) {
    AnnotatedTypeMirror declared = declaredType(expr);
    return declared == null ? null : declared.getPrimaryAnnotationInHierarchy(top);
  }

  /**
   * Returns the annotation, in this hierarchy, on the upper bound of the declared type of {@code
   * expr}, if the declared type is a type variable or wildcard that has no primary annotation. For
   * example, if {@code arr} has type {@code T[]} and the upper bound of {@code T} is annotated as
   * {@code @CalledMethodsPredicate("a && !b")}, then the result for {@code arr[0]} is that
   * annotation.
   *
   * @param expr an expression
   * @return the annotation on the upper bound of the declared type of {@code expr}, or null if it
   *     is not known or if {@link #declaredAnnotation} returns an annotation
   */
  /*package-private*/ @Nullable AnnotationMirror declaredUpperBoundAnnotation(JavaExpression expr) {
    AnnotatedTypeMirror declared = declaredType(expr);
    return declared == null || declared.getPrimaryAnnotationInHierarchy(top) != null
        ? null
        : upperBoundAnnotation(declared);
  }

  /**
   * Returns the annotation, in this hierarchy, on the upper bound of a type variable or wildcard.
   *
   * @param type a type that has no primary annotation in this hierarchy
   * @return the annotation on the upper bound of {@code type}, or null if there is none or if
   *     {@code type} is neither a type variable nor a wildcard
   */
  private @Nullable AnnotationMirror upperBoundAnnotation(AnnotatedTypeMirror type) {
    return type.getKind() == TypeKind.TYPEVAR || type.getKind() == TypeKind.WILDCARD
        ? AnnotatedTypes.findEffectiveAnnotationInHierarchy(qualHierarchy, type, top, true)
        : null;
  }

  /**
   * Returns an annotation that describes an expression whose type is a type variable or wildcard
   * with the given upper bound, given what dataflow has inferred about the expression. The inferred
   * value of a type variable can record accumulated values even if it has no annotation.
   *
   * <p>If dataflow has inferred that values have been accumulated, then the result is the result of
   * accumulating them into the upper bound. If dataflow has inferred a predicate, then values that
   * neither the upper bound nor the predicate determines might have been accumulated, so the result
   * combines the predicate with only what the upper bound says about values having been
   * accumulated.
   *
   * @param upperBound the annotation on the upper bound of the type of the expression
   * @param value the inferred value of the expression
   * @return an annotation that describes the expression, or null if dataflow has inferred nothing
   *     about accumulated values or if {@code upperBound} is neither a predicate nor an
   *     accumulator, in which case the upper bound describes the expression
   */
  /*package-private*/ @Nullable AnnotationMirror refineUpperBound(
      AnnotationMirror upperBound, AccumulationValue value) {
    if (!isPredicate(upperBound) && !isAccumulatorAnnotation(upperBound)) {
      return null;
    }
    AnnotationMirror valueAnno =
        qualHierarchy.findAnnotationInHierarchy(value.getAnnotations(), top);
    AnnotationMirror base = upperBound;
    boolean isRefined = false;
    Set<String> accumulated = new LinkedHashSet<>();
    if (valueAnno != null) {
      if (isPredicate(valueAnno)) {
        AnnotationMirror positiveUpperBound =
            isPredicate(upperBound)
                ? forgetNegativeFacts(upperBound)
                : accumulatorAsOpenPredicate(upperBound);
        base = qualHierarchy.greatestLowerBoundQualifiersOnly(valueAnno, positiveUpperBound);
        if (base == null) {
          throw new BugInCF("no glb of %s and %s", valueAnno, upperBound);
        }
        isRefined = true;
      } else if (isAccumulatorAnnotation(valueAnno)) {
        accumulated.addAll(getAccumulatedValues(valueAnno));
      } else {
        // The value is bottom.
        return null;
      }
    }
    Set<String> valueAccumulated = value.getAccumulatedValues();
    if (valueAccumulated != null) {
      accumulated.addAll(valueAccumulated);
    }
    return isRefined || !accumulated.isEmpty() ? accumulateInto(base, accumulated) : null;
  }

  /**
   * Returns the declared type of {@code expr}: the declared type of a variable or field, the
   * declared return type of a method, or the declared component type of an array. The declared type
   * of an instance field, or the declared return type of an instance method, that might contain a
   * type variable (see {@link #mightContainTypeVariable}) is adapted to the declared type of its
   * receiver, if that is known. For example, if {@code h} has declared type {@code
   * Box<@CalledMethodsPredicate("a && !b") Req>} and field {@code f} of {@code Box<T>} has type
   * {@code T}, then the declared type of {@code h.f} is {@code @CalledMethodsPredicate("a && !b")
   * Req}. Likewise for {@code h.items[0]}, if field {@code items} of {@code Box<T>} has type {@code
   * T[]}. Likewise if the declared type of {@code h} is a type variable whose upper bound is {@code
   * Box<@CalledMethodsPredicate("a && !b") Req>}. Likewise if the receiver is {@code this} and the
   * field is inherited from such a type, as in a class that extends {@code
   * Box<@CalledMethodsPredicate("a && !b") Req>}.
   *
   * @param expr an expression
   * @return the declared type of {@code expr}, or null if it is not known
   */
  private @Nullable AnnotatedTypeMirror declaredType(JavaExpression expr) {
    if (expr instanceof LocalVariable local) {
      return getAnnotatedType(local.getElement());
    } else if (expr instanceof FieldAccess fieldAccess) {
      VariableElement field = fieldAccess.getField();
      AnnotatedTypeMirror fieldType = getAnnotatedType(field);
      if (!fieldAccess.isStatic() && mightContainTypeVariable(fieldType)) {
        AnnotatedTypeMirror receiverType = declaredReceiverType(fieldAccess.getReceiver());
        if (receiverType != null) {
          return AnnotatedTypes.asMemberOf(types, this, receiverType, field);
        }
      }
      return fieldType;
    } else if (expr instanceof MethodCall methodCall) {
      ExecutableElement method = methodCall.getElement();
      AnnotatedTypeMirror returnType = getAnnotatedType(method).getReturnType();
      if (!ElementUtils.isStatic(method) && mightContainTypeVariable(returnType)) {
        AnnotatedTypeMirror receiverType = declaredReceiverType(methodCall.getReceiver());
        if (receiverType != null) {
          return AnnotatedTypes.asMemberOf(types, this, receiverType, method).getReturnType();
        }
      }
      return returnType;
    } else if (expr instanceof ArrayAccess arrayAccess) {
      AnnotatedTypeMirror arrayType = declaredType(arrayAccess.getArray());
      if (arrayType instanceof AnnotatedArrayType annotatedArrayType) {
        return annotatedArrayType.getComponentType();
      }
    }
    return null;
  }

  /**
   * Returns true if {@code type} might contain a type variable that determines the type of an
   * expression that is accessed through an expression of type {@code type}. That is the case if
   * {@code type} is a type variable or a wildcard, as for a field of type {@code T}; if it is a
   * parameterized type, as for a field of type {@code Box<T>}, whose own fields might have type
   * {@code T}; if a type that encloses it is a parameterized type, as for a field whose type is an
   * inner class of {@code Outer<T>}; or if it is an array of such a type, as for a field of type
   * {@code T[]}.
   *
   * @param type a type
   * @return true if {@code type} might contain a type variable
   */
  private static boolean mightContainTypeVariable(AnnotatedTypeMirror type) {
    while (type instanceof AnnotatedArrayType arrayType) {
      type = arrayType.getComponentType();
    }
    if (type.getKind() == TypeKind.TYPEVAR || type.getKind() == TypeKind.WILDCARD) {
      return true;
    }
    if (type instanceof AnnotatedDeclaredType declaredType) {
      for (AnnotatedDeclaredType t = declaredType; t != null; t = t.getEnclosingType()) {
        if (!t.getTypeArguments().isEmpty()) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns the declared type of {@code receiver}, for viewpoint-adapting the type of a member to
   * it. If {@code receiver} is {@code this}, the result is the type of its class, because the
   * member might be inherited from a generic superclass, as in a class that extends {@code
   * Box<@CalledMethodsPredicate("a && !b") Req>}. Likewise if {@code receiver} is {@code super},
   * whose class is the innermost class that encloses the code that dataflow is analyzing.
   *
   * @param receiver the receiver of a field access or a method call
   * @return the declared type of {@code receiver}, or null if it is not known or if it is neither a
   *     declared type nor a type variable (for which {@link AnnotatedTypes#asMemberOf} uses the
   *     upper bound)
   */
  private @Nullable AnnotatedTypeMirror declaredReceiverType(JavaExpression receiver) {
    AnnotatedTypeMirror receiverType;
    if (receiver instanceof ThisReference) {
      TypeElement thisClass = TypesUtils.getTypeElement(receiver.getType());
      receiverType = thisClass == null ? null : getAnnotatedType(thisClass);
    } else if (receiver instanceof SuperReference) {
      // The type of `super` is the superclass, without the annotations on its type arguments, so
      // use the type of the subclass.
      TypeElement thisClass = classBeingAnalyzed();
      receiverType = thisClass == null ? null : getAnnotatedType(thisClass);
    } else {
      receiverType = declaredType(receiver);
    }
    if (receiverType != null
        && (receiverType.getKind() == TypeKind.DECLARED
            || receiverType.getKind() == TypeKind.TYPEVAR)) {
      return receiverType;
    }
    return null;
  }

  /**
   * Returns the innermost class that encloses the code that dataflow is currently analyzing.
   *
   * @return the innermost class that encloses the code that dataflow is currently analyzing, or
   *     null if dataflow is not running or the class cannot be determined
   */
  private @Nullable TypeElement classBeingAnalyzed() {
    Tree tree = analysis.getCurrentNodeTree();
    TreePath path = tree == null ? null : getPath(tree);
    ClassTree classTree = path == null ? null : TreePathUtil.enclosingClass(path);
    return classTree == null ? null : TreeUtils.elementFromDeclaration(classTree);
  }

  /**
   * Returns true if evaluating any of the given expressions might invoke a method or constructor.
   * The bodies of lambda expressions are not evaluated when the lambda expression is.
   *
   * @param trees expressions
   * @return true if evaluating any of {@code trees} might invoke a method or constructor
   */
  /*package-private*/ static boolean mightInvokeMethod(List<? extends ExpressionTree> trees) {
    MethodInvocationScanner scanner = new MethodInvocationScanner();
    for (ExpressionTree tree : trees) {
      if (Boolean.TRUE.equals(scanner.scan(tree, null))) {
        return true;
      }
    }
    return false;
  }

  /**
   * A scanner that returns true if evaluating a tree might invoke a method or constructor. The
   * bodies of lambda expressions are not evaluated when the lambda expression is.
   */
  private static class MethodInvocationScanner extends TreeScanner<Boolean, Void> {
    /** Creates a MethodInvocationScanner. */
    MethodInvocationScanner() {}

    @Override
    public Boolean reduce(@Nullable Boolean r1, @Nullable Boolean r2) {
      return Boolean.TRUE.equals(r1) || Boolean.TRUE.equals(r2);
    }

    @Override
    public Boolean visitMethodInvocation(MethodInvocationTree tree, Void p) {
      return true;
    }

    @Override
    public Boolean visitNewClass(NewClassTree tree, Void p) {
      return true;
    }

    @Override
    public Boolean visitLambdaExpression(LambdaExpressionTree tree, Void p) {
      return false;
    }
  }

  /**
   * Returns a predicate that retains only what {@code predicateAnno} says about values having been
   * accumulated, and not what it says about values not having been accumulated. The result remains
   * true after any accumulation into a value that {@code predicateAnno} describes. The result is
   * imprecise: it is the conjunction of the names that {@code predicateAnno} requires.
   *
   * @param predicateAnno a predicate annotation
   * @return {@code predicateAnno} if it contains no negation; otherwise, a weaker predicate that
   *     contains no negation
   */
  /*package-private*/ AnnotationMirror forgetNegativeFacts(AnnotationMirror predicateAnno) {
    String pred = convertToPredicate(predicateAnno);
    if (pred.isEmpty()) {
      return predicateAnno;
    }
    Expression expr;
    try {
      expr = StaticJavaParser.parseExpression(pred);
    } catch (ParseProblemException e) {
      // The visitor reports the unparsable predicate.
      return createPredicateAnnotation("true");
    }
    // The only unary operator in a valid predicate is logical complement.
    if (expr.findAll(UnaryExpr.class).isEmpty()) {
      return predicateAnno;
    }
    // Fold literals, so that for "(a || false) && !b", the result requires a.
    Set<String> required = requiredNames(simplifyBooleanExpression(expr));
    return createPredicateAnnotation(required.isEmpty() ? "true" : String.join(" && ", required));
  }

  /**
   * Returns names that the predicate {@code predicateAnno} requires to have been accumulated. The
   * result is computed syntactically: a conjunction requires the names that either operand
   * requires, and a disjunction requires the names that both operands require. For example, for
   * {@code "a && (b && c || b && d) && !e"}, the result is {@code a} and {@code b}. Boolean
   * literals are folded first, so for {@code "a || false"}, the result is {@code a}.
   *
   * @param predicateAnno a predicate annotation
   * @return names that every value that {@code predicateAnno} describes has accumulated
   */
  protected Set<String> requiredNames(AnnotationMirror predicateAnno) {
    String pred = convertToPredicate(predicateAnno);
    if (pred.isEmpty()) {
      return Collections.emptySet();
    }
    Expression expr;
    try {
      expr = StaticJavaParser.parseExpression(pred);
    } catch (ParseProblemException e) {
      // The visitor reports the unparsable predicate.
      return Collections.emptySet();
    }
    return requiredNames(simplifyBooleanExpression(expr));
  }

  /**
   * Returns true if this checker has a predicate annotation.
   *
   * @return true if this checker has a predicate annotation
   */
  /*package-private*/ boolean supportsPredicates() {
    return predicate != null;
  }

  /**
   * Returns a predicate that says that the values of the accumulator {@code accumulatorAnno} have
   * been accumulated, and that says nothing about other values. By contrast, {@code
   * accumulatorAnno} itself is treated as saying that no other value has been accumulated. An
   * accumulated value that cannot be represented as a name in a predicate, such as {@code "true"}
   * or {@code "a || b"}, does not appear in the result.
   *
   * <p>This method must not be called if this checker has no predicate annotation (see {@link
   * #supportsPredicates}).
   *
   * @param accumulatorAnno an accumulator annotation
   * @return a predicate that says that the values of {@code accumulatorAnno} have been accumulated
   */
  /*package-private*/ AnnotationMirror accumulatorAsOpenPredicate(
      AnnotationMirror accumulatorAnno) {
    List<String> names = getAccumulatedValues(accumulatorAnno);
    names.removeIf(value -> !isPredicateName(value));
    return createPredicateAnnotation(names.isEmpty() ? "true" : String.join(" && ", names));
  }

  @Override
  protected TreeAnnotator createTreeAnnotator() {
    return new ListTreeAnnotator(super.createTreeAnnotator(), new AccumulationTreeAnnotator(this));
  }

  /**
   * {@inheritDoc}
   *
   * <p>A predicate describes a value at a particular time, and accumulating values into the value
   * can falsify it. For example, after {@code b} is accumulated into a value whose declared type is
   * {@code "a && !b"}, its type is {@code "b && (a)"}, which is not a subtype of the declared type.
   * Therefore, if either the declared or the inferred annotation is a predicate, this
   * implementation uses the inferred annotation even if it is not a subtype of the declared one.
   *
   * <p>Dataflow records values accumulated into an expression whose type is a type variable in
   * {@link AccumulationValue#getAccumulatedValues()} rather than in an annotation. This
   * implementation accumulates those values into the primary annotation of {@code type}. If {@code
   * type} is a type variable with no primary annotation, this implementation instead refines the
   * upper bound of {@code type}; see {@link #refineUpperBound} and {@link
   * #replaceUpperBoundAnnotation}. For example, after {@code b} is accumulated into a value whose
   * type is a type variable with upper bound {@code "a && !b"}, the upper bound of its type is
   * {@code "b && (a)"}, which does not satisfy {@code "!b"}.
   *
   * <p>If {@code type} is a wildcard with no primary annotation whose upper bound is a predicate,
   * then this implementation gives {@code type} the refined upper bound as its primary annotation.
   */
  @Override
  protected void applyInferredAnnotations(AnnotatedTypeMirror type, AccumulationValue inferred) {
    super.applyInferredAnnotations(type, inferred);
    AnnotationMirror inferredAnno =
        qualHierarchy.findAnnotationInHierarchy(inferred.getAnnotations(), top);
    AnnotationMirror primary = type.getPrimaryAnnotationInHierarchy(top);
    if (primary == null) {
      AnnotationMirror upperBound = upperBoundAnnotation(type);
      if (upperBound != null) {
        AnnotationMirror refined = refineUpperBound(upperBound, inferred);
        if (refined != null) {
          if (type instanceof AnnotatedTypeVariable typeVariable) {
            replaceUpperBoundAnnotation(typeVariable, refined);
          } else if (isPredicate(upperBound)) {
            type.replaceAnnotation(refined);
          }
        }
      }
      return;
    }
    if (inferredAnno != null && (isPredicate(inferredAnno) || isPredicate(primary))) {
      type.replaceAnnotation(inferredAnno);
      return;
    }
    if (inferredAnno != null && !isAccumulatorAnnotation(inferredAnno)) {
      return;
    }

    Set<String> accumulated = new LinkedHashSet<>();
    if (inferredAnno != null) {
      accumulated.addAll(getAccumulatedValues(inferredAnno));
    }
    Set<String> inferredAccumulated = inferred.getAccumulatedValues();
    if (inferredAccumulated != null) {
      accumulated.addAll(inferredAccumulated);
    }
    if (accumulated.isEmpty()) {
      return;
    }
    type.replaceAnnotation(accumulateInto(primary, accumulated));
  }

  /**
   * Replaces the annotation on the upper bound of {@code type}, which has no primary annotation.
   * For example, if the declaration of {@code T} is {@code T extends @CalledMethods("a") Foo}, then
   * after {@code b} is accumulated into an expression whose type is {@code T}, the annotation on
   * the upper bound of the expression's type becomes {@code @CalledMethods({"a", "b"})}.
   *
   * <p>The result represents a value that has type {@code T} and that {@code upperBoundAnno}
   * describes. By contrast, a primary annotation overrides the annotation of the type argument that
   * instantiates {@code T}, so {@code @CalledMethods({"a", "b"}) T} is not a subtype of {@code T}.
   *
   * @param type a use of a type variable, with no primary annotation; is side-effected by this
   *     method
   * @param upperBoundAnno the new annotation on the upper bound; see {@link #refineUpperBound}
   */
  private void replaceUpperBoundAnnotation(
      AnnotatedTypeVariable type, AnnotationMirror upperBoundAnno) {
    // The upper bound can refer to the type variable, as in `T extends Comparable<T>`.  Obtain the
    // upper bound from a copy, so that such references are not affected by the side effect.
    AnnotatedTypeMirror upperBound = type.deepCopy().getUpperBound();
    if (upperBound instanceof AnnotatedTypeVariable upperBoundVariable
        && upperBoundVariable.getPrimaryAnnotationInHierarchy(top) == null) {
      replaceUpperBoundAnnotation(upperBoundVariable, upperBoundAnno);
    } else {
      if (upperBound.getKind() == TypeKind.DECLARED) {
        // The copy shares its type arguments with the original.
        upperBound = upperBound.shallowCopy();
      }
      upperBound.replaceAnnotation(upperBoundAnno);
    }
    type.setUpperBound(upperBound);
  }

  /**
   * Returns the annotation on the declared upper bound of the type variable that is the underlying
   * type of {@code value}.
   *
   * @param value a value
   * @return the annotation on the declared upper bound of the type variable that is the underlying
   *     type of {@code value}; or null if the underlying type is not a type variable or is a
   *     captured type variable, which has no declaration
   */
  /*package-private*/ @Nullable AnnotationMirror declaredUpperBoundAnnotation(
      AccumulationValue value) {
    TypeMirror type = value.getUnderlyingType();
    if (!(type instanceof TypeVariable typeVariable) || TypesUtils.isCapturedTypeVariable(type)) {
      return null;
    }
    return getAnnotatedType(typeVariable.asElement()).getAnnotationInHierarchy(top);
  }

  /**
   * Returns the annotation that results from accumulating {@code values} into a value that {@code
   * anno} describes.
   *
   * @param anno an accumulator, predicate, or bottom annotation
   * @param values the values to accumulate
   * @return the annotation that results from accumulating {@code values} into {@code anno}
   */
  /*package-private*/ AnnotationMirror accumulateInto(AnnotationMirror anno, Set<String> values) {
    if (isPredicate(anno)) {
      return accumulateIntoPredicate(anno, values);
    } else if (isAccumulatorAnnotation(anno)) {
      Set<String> allValues = new LinkedHashSet<>(getAccumulatedValues(anno));
      allValues.addAll(values);
      return createAccumulatorAnnotation(new ArrayList<>(allValues));
    } else {
      return anno;
    }
  }

  /**
   * Returns a type hierarchy that compares two uses of one type variable, neither of which has a
   * primary annotation, by comparing the annotations on their upper bounds. Those annotations can
   * differ because of {@link #replaceUpperBoundAnnotation}.
   *
   * @return the type hierarchy
   */
  @Override
  protected TypeHierarchy createTypeHierarchy() {
    return new DefaultTypeHierarchy(
        checker,
        getQualifierHierarchy(),
        ignoreRawTypeArguments,
        checker.hasOption("invariantArrays")) {
      @Override
      public Boolean visitTypevar_Typevar(
          AnnotatedTypeVariable subtype, AnnotatedTypeVariable supertype, Void p) {
        if (super.visitTypevar_Typevar(subtype, supertype, p)) {
          return true;
        }
        if (subtype.getPrimaryAnnotationInHierarchy(top) != null
            || supertype.getPrimaryAnnotationInHierarchy(top) != null
            || !AnnotatedTypes.haveSameDeclaration(types, subtype, supertype)) {
          return false;
        }
        AnnotationMirror subtypeAnno = subtype.getAnnotationInHierarchy(top);
        AnnotationMirror supertypeAnno = supertype.getAnnotationInHierarchy(top);
        return subtypeAnno != null
            && supertypeAnno != null
            && qualHierarchy.isSubtypeShallow(
                subtypeAnno,
                subtype.getUnderlyingType(),
                supertypeAnno,
                supertype.getUnderlyingType());
      }
    };
  }

  /**
   * This tree annotator implements the following rule(s):
   *
   * <dl>
   *   <dt>RRA
   *   <dd>If a method returns its receiver, and the receiver has an accumulation type, then the
   *       default type of the method's return value is the type of the receiver.
   * </dl>
   */
  protected class AccumulationTreeAnnotator extends TreeAnnotator {

    /**
     * Creates an instance of this tree annotator for the given type factory.
     *
     * @param factory the type factory
     */
    public AccumulationTreeAnnotator(AccumulationAnnotatedTypeFactory factory) {
      super(factory);
    }

    /**
     * Implements rule RRA.
     *
     * <p>This implementation propagates types from the receiver to the return value, without
     * change. Subclasses can override this method to add additional properties, as appropriate.
     *
     * @param tree a method invocation tree
     * @param type the type of {@code tree} (i.e., the return type of the invoked method). Is
     *     (possibly) side-effected by this method.
     * @return nothing, works by side-effect on {@code type}
     */
    @Override
    public Void visitMethodInvocation(MethodInvocationTree tree, AnnotatedTypeMirror type) {
      if (returnsThis(tree)) {
        // There is a @This annotation on the return type of the invoked method.
        ExpressionTree receiverTree = TreeUtils.getReceiverTree(tree.getMethodSelect());
        AnnotationMirror returnAnno = type.getPrimaryAnnotationInHierarchy(top);
        // The invoked method's body satisfies its declared return type before the invocation
        // itself is accumulated into the returned value.  For example, a body of b() that returns
        // `this` satisfies "a || !b" without calling a(), so the declared return type must not be
        // conjoined with "b".
        AnnotationMirror returnAnnoAfter =
            receiverAnnotationAfterInvocation(tree, returnAnno == null ? top : returnAnno);
        AnnotationMirror glbAnno;
        if (receiverTree == null) {
          glbAnno = returnAnnoAfter;
        } else {
          AnnotatedTypeMirror receiverType = getAnnotatedType(receiverTree);
          // The type of the receiver before the call, or top if none exists.
          AnnotationMirror receiverAnnoBefore = receiverType.getPrimaryAnnotationInHierarchy(top);
          // The type of the receiver after the call.  The return type describes the value after
          // the call, so it must not be combined with the type of the receiver before the call.
          AnnotationMirror receiverAnno =
              receiverAnnotationAfterInvocation(
                  tree,
                  accountForKnownEffectsOfInvocation(
                      tree,
                      receiverTree,
                      receiverAnnoBefore == null ? top : receiverAnnoBefore,
                      returnAnno));
          glbAnno =
              qualHierarchy.greatestLowerBoundShallow(
                  returnAnnoAfter,
                  type.getUnderlyingType(),
                  receiverAnno,
                  receiverType.getUnderlyingType());
        }

        type.replaceAnnotation(glbAnno);
      }
      return super.visitMethodInvocation(tree, type);
    }
  }

  @Override
  protected QualifierHierarchy createQualifierHierarchy() {
    return new AccumulationQualifierHierarchy(this.getSupportedTypeQualifiers(), this.elements);
  }

  /**
   * Returns all the values that anno has accumulated.
   *
   * @param anno an accumulator annotation; must not be bottom
   * @return the list of values the annotation has accumulated; it is a new list, so it is safe for
   *     clients to side-effect
   */
  public List<String> getAccumulatedValues(AnnotationMirror anno) {
    if (!isAccumulatorAnnotation(anno)) {
      throw new BugInCF(anno + " isn't an accumulator annotation");
    }
    List<String> values =
        AnnotationUtils.getElementValueArrayOrNull(anno, "value", String.class, false);
    if (values == null) {
      return new ArrayList<>();
    } else {
      return values;
    }
  }

  /**
   * Returns the accumulated values on the given (expression, usually) tree. This differs from
   * calling {@link #getAnnotatedType(Tree)}, because this version takes into account accumulated
   * methods that are stored on the value. This is useful when dealing with accumulated facts on
   * variables whose types are type variables (because type variable types cannot be refined
   * directly, due to the quirks of subtyping between type variables and its interactions with the
   * qualified type system).
   *
   * <p>The returned collection can be either a list or a set.
   *
   * @param tree a tree
   * @return the accumulated values for the given tree, including those stored on the value
   */
  public Collection<String> getAccumulatedValues(Tree tree) {
    AnnotatedTypeMirror type = getAnnotatedType(tree);
    AnnotationMirror anno = type.getPrimaryAnnotationInHierarchy(top);
    if (anno != null && isAccumulatorAnnotation(anno)) {
      return getAccumulatedValues(anno);
    } else if (anno == null) {
      // Handle type variables and wildcards.
      AccumulationValue inferredValue = getInferredValueFor(tree);
      if (inferredValue != null) {
        Set<String> accumulatedValues = inferredValue.getAccumulatedValues();
        if (accumulatedValues != null) {
          return accumulatedValues;
        }
      }
    }
    return Collections.emptyList();
  }

  /**
   * All accumulation analyses share a similar type hierarchy. This class implements the subtyping,
   * LUB, and GLB for that hierarchy. The lattice looks like:
   *
   * <pre>
   *       acc()
   *      /   \
   * acc(x)   acc(y) ...
   *      \   /
   *     acc(x,y) ...
   *        |
   *      bottom
   * </pre>
   *
   * Predicate subtyping is defined as follows:
   *
   * <ul>
   *   <li>An accumulator is a subtype of a predicate if substitution from the accumulator to the
   *       predicate makes the predicate true. For example, {@code Acc(A)} is a subtype of {@code
   *       AccPred("A || B")}, because when A is replaced with {@code true} and B is replaced with
   *       {@code false}, the resulting boolean formula evaluates to true.
   *   <li>A predicate P is a subtype of an accumulator iff after converting the accumulator into a
   *       predicate representing the conjunction of its elements, P is a subtype of that predicate
   *       according to the rule for subtyping between two predicates defined below. If some element
   *       of the accumulator is not a name (for example, it is {@code "true"} or {@code "a || b"}),
   *       then no predicate other than {@code "false"} is a subtype of the accumulator, not even a
   *       predicate whose text is the same as that element: a predicate cannot express that such an
   *       element has been accumulated. For example, the predicate {@code "true"} is not a subtype
   *       of an accumulator whose element is {@code "true"}.
   *   <li>A predicate P is a subtype of another predicate Q iff P implies Q, as decided by the
   *       extension point {@link #isPredicateSubtype(String, String)}. The predicates {@code ""}
   *       and {@code "true"} are top, and the predicate {@code "false"} is bottom.
   * </ul>
   */
  protected class AccumulationQualifierHierarchy extends ElementQualifierHierarchy {

    /**
     * Creates an AccumulationQualifierHierarchy from the given classes.
     *
     * @param qualifierClasses classes of annotations that are the qualifiers for this hierarchy
     * @param elements element utils
     */
    protected AccumulationQualifierHierarchy(
        Collection<Class<? extends Annotation>> qualifierClasses, Elements elements) {
      super(qualifierClasses, elements, AccumulationAnnotatedTypeFactory.this);
    }

    /**
     * GLB in this type system is set union of the arguments of the two annotations, unless one of
     * them is bottom, in which case the result is also bottom.
     */
    @Override
    public AnnotationMirror greatestLowerBoundQualifiers(AnnotationMirror a1, AnnotationMirror a2) {
      if (AnnotationUtils.areSame(a1, bottom) || AnnotationUtils.areSame(a2, bottom)) {
        return bottom;
      }
      if (AnnotationUtils.areSame(a1, a2)) {
        // Conjoining a predicate with itself would double its size.
        return a1;
      }

      if (isPolymorphicQualifier(a1) && isPolymorphicQualifier(a2)) {
        return a1;
      } else if (isPolymorphicQualifier(a1) || isPolymorphicQualifier(a2)) {
        return bottom;
      }

      // If either is a predicate, then both should be converted to predicates and and-ed.  An
      // accumulated value that cannot be represented as a name, such as "a || b", is omitted
      // rather than being interpreted as predicate syntax, which would claim that a or b has been
      // accumulated.  Omitting it yields a weaker result, which is sound.
      if (isPredicate(a1) || isPredicate(a2)) {
        // Check for an operand that is top before the conversion, which can convert a non-empty
        // accumulator to a top predicate.  Otherwise, the result would depend on the order of the
        // operands:  the glb of the predicate "true" and an accumulator whose element is "a || b"
        // would be the predicate "true" in one order.
        if (isEquivalentToTop(a1)) {
          return a2;
        } else if (isEquivalentToTop(a2)) {
          return a1;
        }
        String a1Pred = convertToPredicateForLub(a1);
        String a2Pred = convertToPredicateForLub(a2);
        if (isTopPredicate(a1Pred) || isBottomPredicate(a2Pred)) {
          return a2;
        } else if (isTopPredicate(a2Pred) || isBottomPredicate(a1Pred)) {
          return a1;
        }
        if (isPredicate(a1) && isPredicate(a2)) {
          // Returning the stronger predicate, rather than their conjunction, keeps the predicate
          // small.  For example, repeated equality tests between two variables whose predicates
          // are equivalent would otherwise double the size of the predicate each time.
          if (isSubtypeQualifiers(a1, a2)) {
            return a1;
          } else if (isSubtypeQualifiers(a2, a1)) {
            return a2;
          }
        }
        return boundedConjunction(a1Pred, a2Pred);
      }

      List<String> a1Val = getAccumulatedValues(a1);
      List<String> a2Val = getAccumulatedValues(a2);
      // Avoid creating new annotation objects in the common case.
      if (a1Val.containsAll(a2Val)) {
        return a1;
      }
      if (a2Val.containsAll(a1Val)) {
        return a2;
      }
      a1Val.addAll(a2Val); // union
      return createAccumulatorAnnotation(a1Val);
    }

    /**
     * LUB in this type system is set intersection of the arguments of the two annotations, unless
     * one of them is bottom, in which case the result is the other annotation.
     */
    @Override
    public AnnotationMirror leastUpperBoundQualifiers(AnnotationMirror a1, AnnotationMirror a2) {
      // The predicate "false" is equivalent to bottom.  Check for it before polymorphic
      // qualifiers, so that the LUB of a polymorphic qualifier and bottom is the polymorphic
      // qualifier.
      if (AnnotationUtils.areSame(a1, bottom)
          || (isPredicate(a1) && isBottomPredicate(getPredicateValue(a1)))) {
        return a2;
      } else if (AnnotationUtils.areSame(a2, bottom)
          || (isPredicate(a2) && isBottomPredicate(getPredicateValue(a2)))) {
        return a1;
      }
      if (AnnotationUtils.areSame(a1, a2)) {
        // Disjoining a predicate with itself would double its size.  For example, the then and
        // else stores after a method invocation can be identical, and they are joined.
        return a1;
      }

      if (isPolymorphicQualifier(a1) && isPolymorphicQualifier(a2)) {
        return a1;
      } else if (isPolymorphicQualifier(a1) || isPolymorphicQualifier(a2)) {
        return top;
      }

      // If either is a predicate, then both should be converted to predicates and or-ed.
      if (isPredicate(a1) || isPredicate(a2)) {
        String a1Pred = convertToPredicateForLub(a1);
        String a2Pred = convertToPredicateForLub(a2);
        if (isBottomPredicate(a2Pred)) {
          return a1;
        } else if (isBottomPredicate(a1Pred)) {
          return a2;
        } else if (isTopPredicate(a1Pred)) {
          return topForLub(a1);
        } else if (isTopPredicate(a2Pred)) {
          return topForLub(a2);
        }
        if (isPredicate(a1) && isPredicate(a2)) {
          // Returning the weaker predicate, rather than their disjunction, keeps the predicate
          // small.  It also lets the analysis reach a fixed point at the head of a loop that
          // accumulates into a predicate:  each disjunction would differ from the previous one.
          if (isSubtypeQualifiers(a1, a2)) {
            return a2;
          } else if (isSubtypeQualifiers(a2, a1)) {
            return a1;
          }
        } else if (isPredicate(a1) && isSubtypeQualifiers(a2, a1)) {
          // Likewise for an accumulator that satisfies the predicate, as when a loop assigns a
          // variable whose predicate is "a || b" a value whose type is @CalledMethods("a").  The
          // accumulator is not returned when the predicate is a subtype of it:  the accumulator is
          // treated as saying that no other value has been accumulated, but the predicate is not.
          return a1;
        } else if (isPredicate(a2) && isSubtypeQualifiers(a1, a2)) {
          return a2;
        }
        return boundedDisjunction(a1Pred, a2Pred);
      }

      List<String> a1Val = getAccumulatedValues(a1);
      List<String> a2Val = getAccumulatedValues(a2);
      // Avoid creating new annotation objects in the common case.
      if (a1Val.containsAll(a2Val)) {
        return a2;
      }
      if (a2Val.containsAll(a1Val)) {
        return a1;
      }
      a1Val.retainAll(a2Val); // intersection
      return createAccumulatorAnnotation(a1Val);
    }

    /**
     * Returns true if {@code anno} is top: a predicate such as {@code "true"} that {@link
     * #isTopPredicate} recognizes, or an accumulator with no values. Unlike checking the result of
     * {@link #convertToPredicateForLub}, this returns false for a non-empty accumulator whose
     * values cannot be represented as names.
     *
     * @param anno an annotation that is not polymorphic
     * @return true if {@code anno} is top
     */
    private boolean isEquivalentToTop(AnnotationMirror anno) {
      if (isPredicate(anno)) {
        return isTopPredicate(getPredicateValue(anno));
      }
      return isAccumulatorAnnotation(anno) && getAccumulatedValues(anno).isEmpty();
    }

    /**
     * Returns the lub of {@code anno} and another annotation, given that {@link
     * #convertToPredicateForLub} converts {@code anno} to a top predicate. If {@code anno} is a
     * non-empty accumulator, then the conversion omitted its values that cannot be represented as
     * names in a predicate, so {@code anno} is not top, and the lub is the predicate {@code
     * "true"}. Otherwise, {@code anno} is top, and it is the lub.
     *
     * @param anno an annotation that {@link #convertToPredicateForLub} converts to a top predicate
     * @return the lub of {@code anno} and any predicate
     */
    private AnnotationMirror topForLub(AnnotationMirror anno) {
      if (isAccumulatorAnnotation(anno) && !getAccumulatedValues(anno).isEmpty()) {
        // Not the accumulator:  the other operand need not have accumulated its values.
        return createPredicateAnnotation("true");
      }
      return anno;
    }

    /**
     * Converts the given annotation to a predicate, for use in a lub or a glb. If {@code anno} is
     * an accumulator, then its values that cannot be represented as names in a predicate, such as
     * {@code "true"} or {@code "a || b"}, are omitted, rather than being interpreted as predicate
     * syntax. Omitting them yields a weaker predicate, which is sound for a lub. For a glb, the
     * result is weaker than the greatest lower bound, which is sound for a refinement: it retains
     * fewer facts.
     *
     * @param anno an annotation
     * @return a predicate that {@code anno} implies; can be the empty string, which is top
     */
    private String convertToPredicateForLub(AnnotationMirror anno) {
      if (isAccumulatorAnnotation(anno)) {
        List<String> values = getAccumulatedValues(anno);
        if (!values.isEmpty() && !areAllPredicateNames(values)) {
          return convertToPredicate(accumulatorAsOpenPredicate(anno));
        }
      }
      return convertToPredicate(anno);
    }

    /**
     * {@inheritDoc}
     *
     * <p>isSubtype in this type system is subset.
     */
    @Override
    public boolean isSubtypeQualifiers(AnnotationMirror subAnno, AnnotationMirror superAnno) {
      if (AnnotationUtils.areSame(subAnno, bottom)
          || (isPredicate(subAnno) && isBottomPredicate(getPredicateValue(subAnno)))) {
        return true;
      } else if (AnnotationUtils.areSame(superAnno, bottom)) {
        return false;
      }

      if (isPolymorphicQualifier(subAnno)) {
        if (isPolymorphicQualifier(superAnno)) {
          return true;
        } else {
          // Use this slightly more expensive conversion here because this is a rare code
          // path and it's simpler to read than checking for both predicate and
          // non-predicate forms of top.
          return isTopPredicate(convertToPredicate(superAnno));
        }
      } else if (isPolymorphicQualifier(superAnno)) {
        // Polymorphic annotations are only a supertype of other polymorphic annotations and
        // the bottom type, both of which have already been checked above.
        return false;
      }

      if (isPredicate(subAnno)) {
        String subPred = convertToPredicate(subAnno);
        String superPred = convertToPredicate(superAnno);
        if (isAccumulatorAnnotation(superAnno)
            && !areAllPredicateNames(getAccumulatedValues(superAnno))) {
          // Converting the accumulator to a predicate would interpret an accumulated value such as
          // "true" or "a || b" as predicate syntax rather than as an atom.  A predicate cannot
          // express that such a value has been accumulated, even if its text is the same.
          return false;
        }
        return isPredicateSubtype(subPred, superPred);
      } else if (isPredicate(superAnno)) {
        return evaluatePredicate(subAnno, convertToPredicate(superAnno));
      }

      List<String> subVal = getAccumulatedValues(subAnno);
      List<String> superVal = getAccumulatedValues(superAnno);
      return subVal.containsAll(superVal);
    }
  }

  /**
   * Returns a predicate that is implied by both {@code p1} and {@code p2}. It is their disjunction,
   * unless that would contain more than {@link #MAX_NAME_OCCURRENCES_FOR_ACCUMULATION} occurrences
   * of names or more than {@link #MAX_NAMES_FOR_IMPLICATION} distinct names. In those cases, the
   * result is the conjunction of the names that both predicates require, which is sound but
   * imprecise; or, if {@link #isPredicateSubtype} does not decide that each predicate implies that
   * conjunction (for example, because a predicate contains a negation and too many names), the
   * result is {@code "true"}. Without the first bound, a sequence of joins, such as after a
   * sequence of {@code if} statements, could double the size of a predicate at each join. Without
   * the second, {@link #isPredicateSubtype} could not decide that either predicate implies the
   * disjunction, so neither would be a subtype of the result.
   *
   * <p>The result is also {@code "true"} if {@link #isPredicateSubtype} does not consider each
   * predicate a subtype of their disjunction, because a predicate contains an unsatisfiable
   * operand, such as {@code "a && !a"} or {@code "!true"}. Otherwise, the result would not be an
   * upper bound, and repeated joins with such a predicate, as at the head of a loop, would create
   * ever-larger disjunctions.
   *
   * @param p1 a non-empty predicate
   * @param p2 a non-empty predicate
   * @return a predicate annotation that is a supertype of both {@code p1} and {@code p2}
   */
  private AnnotationMirror boundedDisjunction(String p1, String p2) {
    Expression e1;
    Expression e2;
    try {
      e1 = StaticJavaParser.parseExpression(p1);
      e2 = StaticJavaParser.parseExpression(p2);
    } catch (ParseProblemException e) {
      // The visitor reports the unparsable predicate.
      return createPredicateAnnotation("(" + p1 + ") || (" + p2 + ")");
    }
    if (e1.findAll(NameExpr.class).size() + e2.findAll(NameExpr.class).size()
            <= MAX_NAME_OCCURRENCES_FOR_ACCUMULATION
        && isUsableByImplication(e1, e2)) {
      String disjunction = "(" + p1 + ") || (" + p2 + ")";
      if (isPredicateSubtype(p1, disjunction) && isPredicateSubtype(p2, disjunction)) {
        return createPredicateAnnotation(disjunction);
      }
      // An operand, or an operand of a binary operator in it, is unsatisfiable, as in "a && !a" or
      // "!true", so isPredicateSubtype does not consider it a subtype of the disjunction.  The
      // disjunction would not be an upper bound, and a sequence of joins with such an operand,
      // as at the head of a loop, would create ever-larger disjunctions.
      return createPredicateAnnotation("true");
    }
    Set<String> required = new LinkedHashSet<>(requiredNames(e1));
    required.retainAll(requiredNames(e2));
    if (!required.isEmpty()) {
      // isPredicateSubtype might not decide that an operand implies the conjunction, as when the
      // operand contains a negation and many names.  In that case, the result is "true".
      String conjunction = String.join(" && ", required);
      if (isPredicateSubtype(p1, conjunction) && isPredicateSubtype(p2, conjunction)) {
        return createPredicateAnnotation(conjunction);
      }
    }
    // Not top:  an accumulator is treated as saying that no other value has been accumulated, so
    // the empty accumulator would satisfy a predicate such as "!a".
    return createPredicateAnnotation("true");
  }

  /**
   * Returns the conjunction of {@code p1} and {@code p2}, or a weaker predicate if either:
   *
   * <ul>
   *   <li>The conjunction would contain more than {@link #MAX_NAMES_FOR_IMPLICATION} distinct names
   *       and a negation or a {@code false} literal. {@link #isPredicateSubtype} would not decide
   *       that such a conjunction implies any other predicate, not even one of the names that it
   *       requires, so a value whose type is the conjunction would be unusable.
   *   <li>The conjunction would contain more than {@link #MAX_NAME_OCCURRENCES_FOR_ACCUMULATION}
   *       occurrences of names.
   * </ul>
   *
   * In those cases, the result is the conjunction of the names that either predicate requires. That
   * is weaker than the greatest lower bound, which is sound for a refinement: it retains fewer
   * facts.
   *
   * <p>If the conjunction is usable and every conjunct of one predicate is also a conjunct of the
   * other, then the result is the other predicate. Without this rule, repeated equality tests
   * between two variables whose predicates have the same conjuncts in different orders would double
   * the size of the predicate each time.
   *
   * @param p1 a non-empty predicate
   * @param p2 a non-empty predicate
   * @return a predicate annotation that implies {@code p1} and {@code p2}, or one that retains the
   *     names that they require
   */
  private AnnotationMirror boundedConjunction(String p1, String p2) {
    String conjunction = "(" + p1 + ") && (" + p2 + ")";
    Set<String> conjuncts1 = new LinkedHashSet<>();
    Set<String> conjuncts2 = new LinkedHashSet<>();
    int numNameOccurrences;
    Expression expr;
    try {
      Expression e1 = StaticJavaParser.parseExpression(p1);
      Expression e2 = StaticJavaParser.parseExpression(p2);
      addConjuncts(e1, conjuncts1);
      addConjuncts(e2, conjuncts2);
      numNameOccurrences = e1.findAll(NameExpr.class).size() + e2.findAll(NameExpr.class).size();
      expr = simplifyBooleanExpression(StaticJavaParser.parseExpression(conjunction));
    } catch (ParseProblemException e) {
      // The visitor reports the unparsable predicate.
      return createPredicateAnnotation(conjunction);
    }
    Set<String> nameSet = new LinkedHashSet<>();
    for (NameExpr name : expr.findAll(NameExpr.class)) {
      nameSet.add(name.getNameAsString());
    }
    if (nameSet.size() <= MAX_NAMES_FOR_IMPLICATION || isPositive(expr)) {
      boolean contains1 = conjuncts2.containsAll(conjuncts1);
      boolean contains2 = conjuncts1.containsAll(conjuncts2);
      if (contains1 && contains2) {
        // Choose in a way that does not depend on the order of the operands.
        return createPredicateAnnotation(p1.compareTo(p2) <= 0 ? p1 : p2);
      } else if (contains1) {
        return createPredicateAnnotation(p2);
      } else if (contains2) {
        return createPredicateAnnotation(p1);
      }
      if (numNameOccurrences <= MAX_NAME_OCCURRENCES_FOR_ACCUMULATION) {
        return createPredicateAnnotation(conjunction);
      }
    }
    Set<String> required = requiredNames(expr);
    return createPredicateAnnotation(required.isEmpty() ? "true" : String.join(" && ", required));
  }

  /**
   * Adds the string representation of each conjunct of {@code expr} to {@code conjuncts}. For
   * example, the conjuncts of {@code "a && ((b || c) && !d)"} are {@code "a"}, {@code "b || c"},
   * and {@code "!d"}.
   *
   * @param expr a JavaParser boolean expression
   * @param conjuncts the set to add to; side-effected by this method
   */
  private static void addConjuncts(Expression expr, Set<String> conjuncts) {
    if (expr.isEnclosedExpr()) {
      addConjuncts(expr.asEnclosedExpr().getInner(), conjuncts);
    } else if (expr.isBinaryExpr()
        && expr.asBinaryExpr().getOperator() == BinaryExpr.Operator.AND) {
      addConjuncts(expr.asBinaryExpr().getLeft(), conjuncts);
      addConjuncts(expr.asBinaryExpr().getRight(), conjuncts);
    } else {
      conjuncts.add(expr.toString());
    }
  }

  /**
   * Returns true if {@link #isPredicateSubtype} can decide that {@code e1} and {@code e2} each
   * imply their disjunction: if the disjunction contains at most {@link #MAX_NAMES_FOR_IMPLICATION}
   * distinct names. With more names, {@link #isPredicateSubtype} accepts a supertype only if the
   * prospective subtype contains no negation.
   *
   * @param e1 a JavaParser boolean expression
   * @param e2 a JavaParser boolean expression
   * @return true if {@link #isPredicateSubtype} can decide that {@code e1} and {@code e2} each
   *     imply their disjunction
   */
  private static boolean isUsableByImplication(Expression e1, Expression e2) {
    Set<String> nameSet = new LinkedHashSet<>();
    for (NameExpr name : e1.findAll(NameExpr.class)) {
      nameSet.add(name.getNameAsString());
    }
    for (NameExpr name : e2.findAll(NameExpr.class)) {
      nameSet.add(name.getNameAsString());
    }
    return nameSet.size() <= MAX_NAMES_FOR_IMPLICATION;
  }

  /**
   * The largest number of distinct method names in two predicates for which {@link
   * #isPredicateSubtype} decides implication by enumerating every assignment of truth values to the
   * names.
   */
  private static final int MAX_NAMES_FOR_IMPLICATION = 12;

  /**
   * Extension point for subtyping behavior between predicates. This implementation returns true if
   * {@code p} implies {@code q}: that is, if every assignment of truth values to the method names
   * that makes {@code p} true also makes {@code q} true. For example, {@code "(a) && (!b)"} is a
   * subtype of {@code "a"} and of {@code "!b"}.
   *
   * <p>The prospective supertype ({@code q}) is top if it is the empty string or {@code "true"},
   * and the prospective subtype ({@code p}) is bottom if it is {@code "false"}; in either case,
   * this implementation returns true.
   *
   * <p>Any other unsatisfiable {@code p}, such as {@code "(b) && (!b)"}, is not a subtype of any
   * predicate other than itself and top, even though it vacuously implies every predicate.
   * Likewise, {@code p} is not a subtype of any predicate other than itself and top if some operand
   * of a {@code &&} or {@code ||} operator in {@code p} is unsatisfiable. For example, {@code "(b
   * && !b) || a"} is not a subtype of {@code "a"}. This check is made after boolean literals in
   * {@code p} are folded, so {@code "a || false"} is a subtype of {@code "a"}.
   *
   * <p>If either predicate is unparsable, then this implementation conservatively returns true only
   * if the predicates are equal, if {@code q} is top, or if {@code p} is bottom. If the two
   * predicates contain more than {@link #MAX_NAMES_FOR_IMPLICATION} distinct method names, then
   * this implementation additionally returns true only if {@code p} contains no negation and no
   * {@code false} literal, and {@code q} is true whenever the names that {@code p} requires are
   * true, whatever the values of its other names. For example, such a {@code p} that requires
   * {@code a} is a subtype of {@code "a || z"}, but not of {@code "a && z"} or {@code "!z"}. Such a
   * {@code p} and each operand in it are satisfiable, and {@link #requiredNames} computes exactly
   * the names that it implies. See {@link #isLargePositivePredicateSubtype}.
   *
   * @param p a predicate
   * @param q another predicate
   * @return true if p is a subtype of q
   */
  protected boolean isPredicateSubtype(String p, String q) {
    if (isTopPredicate(q) || isBottomPredicate(p) || p.equals(q)) {
      return true;
    }
    if ("".equals(p)) {
      return false;
    }
    Expression pExpr;
    Expression qExpr;
    try {
      pExpr = StaticJavaParser.parseExpression(p);
      qExpr = StaticJavaParser.parseExpression(q);
    } catch (ParseProblemException e) {
      return false;
    }
    // Fold boolean literals, so that an operand such as the "false" in "a || false" is not
    // rejected below as unsatisfiable.  Folding does not remove a contradiction such as "b && !b".
    pExpr = simplifyBooleanExpression(pExpr);
    Set<String> nameSet = new LinkedHashSet<>();
    for (NameExpr name : pExpr.findAll(NameExpr.class)) {
      nameSet.add(name.getNameAsString());
    }
    for (NameExpr name : qExpr.findAll(NameExpr.class)) {
      nameSet.add(name.getNameAsString());
    }
    if (nameSet.size() > MAX_NAMES_FOR_IMPLICATION) {
      return isLargePositivePredicateSubtype(pExpr, qExpr);
    }
    List<String> names = new ArrayList<>(nameSet);
    // An unsatisfiable p vacuously implies every q, but it does not mean that the value is
    // unreachable: it might be the glb of a fact that held before a call and a fact that holds
    // after the call, such as "(b) && (!b)".  Such a contradiction might also be one branch of a
    // lub, such as "(b && !b) || a".  Therefore, p and each operand of a binary operator in p must
    // be satisfiable.
    List<Expression> mustBeSatisfiable = new ArrayList<>();
    mustBeSatisfiable.add(pExpr);
    for (BinaryExpr binary : pExpr.findAll(BinaryExpr.class)) {
      mustBeSatisfiable.add(binary.getLeft());
      mustBeSatisfiable.add(binary.getRight());
    }
    // isSatisfied[i] is true if some environment makes mustBeSatisfiable.get(i) true.
    boolean[] isSatisfied = new boolean[mustBeSatisfiable.size()];
    int numUnsatisfied = mustBeSatisfiable.size();
    // The number of mappings from names to truth values.
    int numEnvironments = 1 << names.size();
    // Bit i of environment is set iff the environment maps the ith name to true.
    for (int environment = 0; environment < numEnvironments; environment++) {
      List<String> trueVariables = new ArrayList<>(names.size());
      for (int i = 0; i < names.size(); i++) {
        if ((environment & (1 << i)) != 0) {
          trueVariables.add(names.get(i));
        }
      }
      try {
        if (evaluateBooleanExpression(pExpr, trueVariables)
            && !evaluateBooleanExpression(qExpr, trueVariables)) {
          return false;
        }
        for (int i = 0; i < isSatisfied.length; i++) {
          if (!isSatisfied[i]
              && evaluateBooleanExpression(mustBeSatisfiable.get(i), trueVariables)) {
            isSatisfied[i] = true;
            numUnsatisfied--;
          }
        }
      } catch (UserError e) {
        return false;
      }
    }
    // Equality and top were handled above.
    return numUnsatisfied == 0;
  }

  /**
   * Decides whether {@code pExpr} implies {@code qExpr} when together they contain too many names
   * to enumerate. Returns true only if {@code pExpr} contains no negation and no {@code false}
   * literal, and {@code qExpr} is true whenever the names that {@code pExpr} requires are true,
   * whatever the values of its other names. Such a {@code pExpr} implies the conjunction of the
   * names that it requires (see {@link #isPositive}), which implies {@code qExpr}. For example, if
   * {@code pExpr} requires {@code a}, then it implies {@code "a || z"}, but not {@code "a && z"} or
   * {@code "!z"}.
   *
   * @param pExpr a JavaParser boolean expression whose literals have been folded
   * @param qExpr a JavaParser boolean expression
   * @return true if this method decides that {@code pExpr} implies {@code qExpr}
   */
  private boolean isLargePositivePredicateSubtype(Expression pExpr, Expression qExpr) {
    if (!isPositive(pExpr)) {
      return false;
    }
    Set<String> required = requiredNames(pExpr);
    // Decide without enumeration the common case of a requirement that names are accumulated.
    Set<String> qNames = conjoinedNames(qExpr);
    if (qNames != null) {
      return required.containsAll(qNames);
    }
    // The names of qExpr whose values pExpr does not determine.
    Set<String> freeNameSet = new LinkedHashSet<>();
    for (NameExpr name : qExpr.findAll(NameExpr.class)) {
      if (!required.contains(name.getNameAsString())) {
        freeNameSet.add(name.getNameAsString());
      }
    }
    if (freeNameSet.size() > MAX_NAMES_FOR_IMPLICATION) {
      return false;
    }
    List<String> freeNames = new ArrayList<>(freeNameSet);
    int numEnvironments = 1 << freeNames.size();
    // Bit i of environment is set iff the environment maps the ith free name to true.
    for (int environment = 0; environment < numEnvironments; environment++) {
      List<String> trueVariables = new ArrayList<>(required);
      for (int i = 0; i < freeNames.size(); i++) {
        if ((environment & (1 << i)) != 0) {
          trueVariables.add(freeNames.get(i));
        }
      }
      try {
        if (!evaluateBooleanExpression(qExpr, trueVariables)) {
          return false;
        }
      } catch (UserError e) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns the names in {@code expr} if it is a conjunction of names, such as {@code "a && (b &&
   * c)"}, or {@code true}.
   *
   * @param expr a JavaParser boolean expression
   * @return the names in {@code expr} if it is a conjunction of names, or null otherwise
   */
  private static @Nullable Set<String> conjoinedNames(Expression expr) {
    if (expr.isEnclosedExpr()) {
      return conjoinedNames(expr.asEnclosedExpr().getInner());
    } else if (expr.isNameExpr()) {
      return Collections.singleton(expr.asNameExpr().getNameAsString());
    } else if (expr.isBooleanLiteralExpr() && expr.asBooleanLiteralExpr().getValue()) {
      return Collections.emptySet();
    } else if (expr.isBinaryExpr()
        && expr.asBinaryExpr().getOperator() == BinaryExpr.Operator.AND) {
      Set<String> left = conjoinedNames(expr.asBinaryExpr().getLeft());
      Set<String> right = conjoinedNames(expr.asBinaryExpr().getRight());
      if (left == null || right == null) {
        return null;
      }
      Set<String> result = new LinkedHashSet<>(left);
      result.addAll(right);
      return result;
    }
    return null;
  }

  /**
   * Returns true if {@code expr} consists only of names, {@code true} literals, parentheses, and
   * the {@code &&} and {@code ||} operators. Such an expression and each of its subexpressions is
   * true when every name is true, and it implies a name iff {@link #requiredNames} contains it.
   *
   * @param expr a JavaParser boolean expression
   * @return true if {@code expr} contains no negation, no {@code false} literal, and no other
   *     operators
   */
  private static boolean isPositive(Expression expr) {
    if (expr.isEnclosedExpr()) {
      return isPositive(expr.asEnclosedExpr().getInner());
    } else if (expr.isNameExpr()) {
      return true;
    } else if (expr.isBooleanLiteralExpr()) {
      return expr.asBooleanLiteralExpr().getValue();
    } else if (expr.isBinaryExpr()) {
      BinaryExpr.Operator op = expr.asBinaryExpr().getOperator();
      return (op == BinaryExpr.Operator.AND || op == BinaryExpr.Operator.OR)
          && isPositive(expr.asBinaryExpr().getLeft())
          && isPositive(expr.asBinaryExpr().getRight());
    }
    return false;
  }

  /**
   * Returns true if every element of {@code values} can be represented as a name in a predicate.
   * For example, {@code "a"} can, but {@code "true"} and {@code "a || b"} cannot.
   *
   * @param values accumulated values
   * @return true if every element of {@code values} can be a name in a predicate
   */
  private static boolean areAllPredicateNames(Collection<String> values) {
    for (String value : values) {
      if (!isPredicateName(value)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if {@code value} can be represented as a name in a predicate. For example, {@code
   * "a"} can, but {@code "true"} and {@code "a || b"} cannot.
   *
   * @param value an accumulated value
   * @return true if {@code value} can be a name in a predicate
   */
  private static boolean isPredicateName(String value) {
    // isKeyword is also true for the literals true, false, and null.
    return SourceVersion.isIdentifier(value) && !SourceVersion.isKeyword(value);
  }

  /**
   * Returns true if {@code pred} is the empty string or {@code "true"}, each of which is equivalent
   * to top.
   *
   * @param pred a predicate
   * @return true if {@code pred} is the empty string or {@code "true"}
   */
  private static boolean isTopPredicate(String pred) {
    return pred.isEmpty() || pred.equals("true");
  }

  /**
   * Returns true if {@code pred} is {@code "false"}, which is equivalent to bottom.
   *
   * @param pred a predicate
   * @return true if {@code pred} is {@code "false"}
   */
  private static boolean isBottomPredicate(String pred) {
    return pred.equals("false");
  }

  /**
   * Evaluates whether the accumulator annotation {@code subAnno} makes the predicate {@code pred}
   * true.
   *
   * @param subAnno an accumulator annotation
   * @param pred a predicate
   * @return true if the accumulator annotation satisfies the predicate
   */
  protected boolean evaluatePredicate(AnnotationMirror subAnno, String pred) {
    if (!isAccumulatorAnnotation(subAnno)) {
      throw new BugInCF(
          "tried to evaluate a predicate using an annotation that wasn't an accumulator: "
              + subAnno);
    }
    List<String> trueVariables = getAccumulatedValues(subAnno);
    return evaluatePredicate(trueVariables, pred);
  }

  /**
   * Checks that the given annotation either:
   *
   * <ul>
   *   <li>does not contain a predicate, or
   *   <li>contains a parsable predicate
   * </ul>
   *
   * Used by the visitor to throw "predicate" errors; thus must be package-private.
   *
   * @param anm any annotation supported by this checker
   * @return null if there is nothing wrong with the annotation, or an error message indicating the
   *     problem if it has an invalid predicate
   */
  /*package-private*/ @Nullable String isValidPredicate(AnnotationMirror anm) {
    String pred = convertToPredicate(anm);
    try {
      // Evaluation short-circuits, so it might not visit every node, as in "true || 123".
      checkPredicateSyntax(StaticJavaParser.parseExpression(pred));
    } catch (ParseProblemException p) {
      return "unparsable predicate: " + pred + ". Parse exception: " + p;
    } catch (UserError ue) {
      return ue.getLocalizedMessage();
    }
    return null;
  }

  /**
   * Throws UserError if {@code expression} contains a node that a predicate does not support;
   * otherwise does nothing. A predicate supports a name, a boolean literal, parentheses, logical
   * complement, {@code &&}, and {@code ||}.
   *
   * @param expression a JavaParser expression
   * @throws UserError if {@code expression} contains an unsupported node
   */
  private static void checkPredicateSyntax(Expression expression) {
    if (expression.isBooleanLiteralExpr() || expression.isNameExpr()) {
      return;
    } else if (expression.isBinaryExpr()) {
      BinaryExpr.Operator op = expression.asBinaryExpr().getOperator();
      if (op == BinaryExpr.Operator.OR || op == BinaryExpr.Operator.AND) {
        checkPredicateSyntax(expression.asBinaryExpr().getLeft());
        checkPredicateSyntax(expression.asBinaryExpr().getRight());
        return;
      }
    } else if (expression.isEnclosedExpr()) {
      checkPredicateSyntax(expression.asEnclosedExpr().getInner());
      return;
    } else if (expression.isUnaryExpr()
        && expression.asUnaryExpr().getOperator() == UnaryExpr.Operator.LOGICAL_COMPLEMENT) {
      checkPredicateSyntax(expression.asUnaryExpr().getExpression());
      return;
    }
    throw new UserError(
        "encountered an unexpected type of expression in a "
            + "predicate expression: "
            + expression
            + " was of type "
            + expression.getClass());
  }

  /**
   * Evaluates whether treating the variables in {@code trueVariables} as {@code true} literals (and
   * all other names as {@code false} literals) makes the predicate {@code pred} evaluate to true.
   *
   * @param trueVariables a list of names that should be replaced with {@code true}
   * @param pred a predicate
   * @return true if the true variables satisfy the predicate
   */
  protected boolean evaluatePredicate(List<String> trueVariables, String pred) {
    Expression expression;
    try {
      expression = StaticJavaParser.parseExpression(pred);
    } catch (ParseProblemException p) {
      throw new UserError("unparsable predicate: " + pred + ". Parse exception: " + p);
    }
    return evaluateBooleanExpression(expression, trueVariables);
  }

  /**
   * Evaluates a boolean expression, in JavaParser format, that contains only and, or, parentheses,
   * logical complement, name, and boolean literal nodes.
   *
   * @param expression a JavaParser boolean expression
   * @param trueVariables the names of the variables that should be considered "true"; all other
   *     names are considered "false"
   * @return the result of evaluating the expression
   */
  private boolean evaluateBooleanExpression(Expression expression, List<String> trueVariables) {
    if (expression.isBooleanLiteralExpr()) {
      return expression.asBooleanLiteralExpr().getValue();
    } else if (expression.isNameExpr()) {
      return trueVariables.contains(expression.asNameExpr().getNameAsString());
    } else if (expression.isBinaryExpr()) {
      if (expression.asBinaryExpr().getOperator() == BinaryExpr.Operator.OR) {
        return evaluateBooleanExpression(expression.asBinaryExpr().getLeft(), trueVariables)
            || evaluateBooleanExpression(expression.asBinaryExpr().getRight(), trueVariables);
      } else if (expression.asBinaryExpr().getOperator() == BinaryExpr.Operator.AND) {
        return evaluateBooleanExpression(expression.asBinaryExpr().getLeft(), trueVariables)
            && evaluateBooleanExpression(expression.asBinaryExpr().getRight(), trueVariables);
      }
    } else if (expression.isEnclosedExpr()) {
      return evaluateBooleanExpression(expression.asEnclosedExpr().getInner(), trueVariables);
    } else if (expression.isUnaryExpr()) {
      if (expression.asUnaryExpr().getOperator() == UnaryExpr.Operator.LOGICAL_COMPLEMENT) {
        return !evaluateBooleanExpression(expression.asUnaryExpr().getExpression(), trueVariables);
      }
    }
    // This could be a BugInCF if there is a bug in the code above.
    throw new UserError(
        "encountered an unexpected type of expression in a "
            + "predicate expression: "
            + expression
            + " was of type "
            + expression.getClass());
  }

  /**
   * Creates a new predicate annotation from the given string.
   *
   * @param p a valid predicate
   * @return an annotation representing that predicate
   */
  protected AnnotationMirror createPredicateAnnotation(String p) {
    AnnotationBuilder builder = new AnnotationBuilder(processingEnv, predicate);
    builder.setValue("value", p);
    return builder.build();
  }

  /**
   * Returns an annotation that describes a value after {@code values} are accumulated into it,
   * given that the predicate annotation {@code predicateAnno} described the value beforehand.
   *
   * <p>The result is not the conjunction of {@code values} and the predicate, because the predicate
   * describes the value before the accumulation. For example, if a value whose type is {@code "!b"}
   * accumulates {@code b}, then the result is {@code "b"}, not the contradiction {@code "b && !b"}.
   * If a value whose type is {@code "a || !b"} accumulates {@code b}, then the result is {@code
   * "b"}, not {@code "b && (a || !b)"}, which is equivalent to {@code "a && b"}. The result is the
   * conjunction of {@code values} and of what the predicate guarantees regardless of whether each
   * of {@code values} had already been accumulated.
   *
   * <p>The result is a predicate rather than an accumulator, even if it is just the conjunction of
   * {@code values}. An accumulator would be treated as saying that no other value has been
   * accumulated, but the predicate might permit other values to have been accumulated. For example,
   * if a value whose type is {@code "!b"} accumulates {@code b}, then the result is the predicate
   * {@code "b"}, which does not imply {@code "!a"}.
   *
   * <p>An element of {@code values} that cannot be represented as a name in a predicate, such as
   * {@code "true"} or {@code "a || b"}, cannot appear in the result, so the result does not record
   * that it has been accumulated. If no element of {@code values} can be represented as a name,
   * then the result is the predicate {@code "true"}, which makes no claim about which values have
   * been accumulated.
   *
   * <p>If the predicate requires every element of {@code values} that is a name, then the result is
   * {@code predicateAnno} itself, because accumulating those values does not change the value.
   * Likewise if the predicate is {@code "false"}, which is bottom.
   *
   * <p>If the computation would create a large expression, then the result is the conjunction of
   * {@code values} and of names that the predicate requires, which is sound but imprecise. The
   * result is the same if it would contain a negation and more than {@link
   * #MAX_NAMES_FOR_IMPLICATION} distinct names, because {@link #isPredicateSubtype} could not use
   * the negations and they would prevent it from establishing {@code values}. The result is also
   * the same if the predicate contains an unsatisfiable operand that mentions one of {@code
   * values}, as in {@code "(a && !a) || b"} when {@code a} is accumulated. {@link
   * #isPredicateSubtype} does not consider such a predicate to be a subtype of {@code "b"}, and
   * eliminating the unsatisfiable operand would yield the unjustified result {@code "a && b"}.
   *
   * @param predicateAnno a predicate annotation
   * @param values the newly-accumulated values
   * @return an annotation that describes a value whose type was {@code predicateAnno} after it
   *     accumulates {@code values}
   */
  public AnnotationMirror accumulateIntoPredicate(
      AnnotationMirror predicateAnno, Collection<String> values) {
    List<String> valuesList = CollectionsP.withoutDuplicatesSorted(new ArrayList<>(values));
    if (valuesList.isEmpty()) {
      return predicateAnno;
    }
    String pred = convertToPredicate(predicateAnno);
    if (pred.isEmpty()) {
      return createAccumulatorAnnotation(valuesList);
    }
    if (isBottomPredicate(pred)) {
      // The predicate "false" is bottom, which describes no value, so it remains bottom.  Combining
      // it with the values would yield a predicate such as "m && (false)", which isPredicateSubtype
      // does not treat as bottom.
      return predicateAnno;
    }
    // An accumulator would claim that no other value has been accumulated, so the result must be a
    // predicate.  Values that are not names cannot appear in a predicate.  Dropping them is sound.
    valuesList = new ArrayList<>(valuesList);
    valuesList.removeIf(value -> !isPredicateName(value));
    if (valuesList.isEmpty()) {
      return createPredicateAnnotation("true");
    }
    // The values are known to be accumulated, and nothing is known about other values.
    String valuesPred = String.join(" && ", valuesList);
    AnnotationMirror valuesPredAnno = createPredicateAnnotation(valuesPred);
    Expression expr;
    try {
      expr = StaticJavaParser.parseExpression(pred);
    } catch (ParseProblemException e) {
      // The visitor reports the unparsable predicate.
      return valuesPredAnno;
    }
    // Fold literals even if no name is forgotten below.  For example, "a || false" becomes "a", so
    // that the result does not contain the literal "false", which isPredicateSubtype would reject.
    expr = simplifyBooleanExpression(expr);
    if (requiredNames(expr).containsAll(valuesList)) {
      // The values had already been accumulated, so the accumulation does not change the value and
      // the predicate still holds.  Returning it unchanged preserves exact matches.
      return predicateAnno;
    }
    for (String value : valuesList) {
      List<NameExpr> nameOccurrences = expr.findAll(NameExpr.class);
      if (nameOccurrences.stream().noneMatch(n -> n.getNameAsString().equals(value))) {
        continue;
      }
      // Forgetting a name can double the size of the expression.  Forgetting a name that appears in
      // a contradiction that is already in the expression, such as "a && !a", can eliminate the
      // contradiction, which must not establish the other disjuncts.
      if (2 * nameOccurrences.size() > MAX_NAME_OCCURRENCES_FOR_ACCUMULATION
          || hasUnsatisfiableOperandContaining(expr, value)) {
        // Give up on precision, but retain the names that expr requires to have been accumulated.
        // Accumulation is monotonic, so they are still accumulated.
        Set<String> accumulated = new LinkedHashSet<>(valuesList);
        accumulated.addAll(requiredNames(expr));
        return createPredicateAnnotation(String.join(" && ", accumulated));
      }
      expr = simplifyBooleanExpression(forgetName(expr, value));
    }
    if (expr.isBooleanLiteralExpr() && expr.asBooleanLiteralExpr().getValue()) {
      return valuesPredAnno;
    }
    if (valuesList.size() + expr.findAll(NameExpr.class).size()
        > MAX_NAME_OCCURRENCES_FOR_ACCUMULATION) {
      // Even if no name was forgotten, the result would be large.  Retain only the names that are
      // accumulated.
      Set<String> accumulated = new LinkedHashSet<>(valuesList);
      accumulated.addAll(requiredNames(expr));
      return createPredicateAnnotation(String.join(" && ", accumulated));
    }
    if (!expr.findAll(UnaryExpr.class).isEmpty()) {
      Set<String> names = new LinkedHashSet<>(valuesList);
      for (NameExpr name : expr.findAll(NameExpr.class)) {
        names.add(name.getNameAsString());
      }
      if (names.size() > MAX_NAMES_FOR_IMPLICATION) {
        // isPredicateSubtype could not use the negations in the result, and they would prevent it
        // from establishing the accumulated values.  Retain only the names that are accumulated.
        Set<String> accumulated = new LinkedHashSet<>(valuesList);
        accumulated.addAll(requiredNames(expr));
        return createPredicateAnnotation(String.join(" && ", accumulated));
      }
    }
    return createPredicateAnnotation(valuesPred + " && (" + expr + ")");
  }

  /**
   * The largest number of occurrences of names that {@link #accumulateIntoPredicate} permits in the
   * expressions that it creates. Each accumulated value can double the size of the expression, so
   * this bound limits the time and space that {@link #accumulateIntoPredicate} uses.
   */
  private static final int MAX_NAME_OCCURRENCES_FOR_ACCUMULATION = 256;

  /**
   * Returns names that {@code expr} requires to be true. The result is computed syntactically: a
   * conjunction requires the names that either operand requires, and a disjunction requires the
   * names that both operands require. For example, for {@code "a && (b && c || b && d) && !e"}, the
   * result is {@code a} and {@code b}.
   *
   * @param expr a JavaParser boolean expression
   * @return names that every assignment of truth values that makes {@code expr} true maps to true
   */
  private static Set<String> requiredNames(Expression expr) {
    if (expr.isEnclosedExpr()) {
      return requiredNames(expr.asEnclosedExpr().getInner());
    } else if (expr.isNameExpr()) {
      return Collections.singleton(expr.asNameExpr().getNameAsString());
    } else if (expr.isBinaryExpr()) {
      BinaryExpr.Operator op = expr.asBinaryExpr().getOperator();
      if (op == BinaryExpr.Operator.AND || op == BinaryExpr.Operator.OR) {
        Set<String> result = new LinkedHashSet<>(requiredNames(expr.asBinaryExpr().getLeft()));
        Set<String> rightNames = requiredNames(expr.asBinaryExpr().getRight());
        if (op == BinaryExpr.Operator.AND) {
          result.addAll(rightNames);
        } else {
          result.retainAll(rightNames);
        }
        return result;
      }
    }
    return Collections.emptySet();
  }

  /**
   * Returns an expression that is true for an assignment of truth values to names iff {@code expr}
   * is true for that assignment or for the assignment that differs from it only in the value of
   * {@code name}. In other words, the result says what {@code expr} says about every name other
   * than {@code name}, and it says nothing about {@code name}. Does not side-effect {@code expr}.
   *
   * <p>If exactly one of the two cofactors {@code expr[name:=true]} and {@code expr[name:=false]}
   * is unsatisfiable, then the result is the other one. For example, forgetting {@code a} in {@code
   * "(!a || !b) && b"} yields {@code "b"} rather than {@code "((!b) && b) || (b)"}: the
   * unsatisfiable cofactor describes no value, and {@link #isPredicateSubtype} would reject the
   * result because of it. If both cofactors are unsatisfiable, then {@code expr} already contained
   * a contradiction, and the result retains it. Likewise, each cofactor folds to {@code false} an
   * operand that the substitution made unsatisfiable (see {@link #cofactor}).
   *
   * @param expr a JavaParser boolean expression
   * @param name a name that might appear in {@code expr}
   * @return {@code expr[name:=true] || expr[name:=false]}, possibly without an unsatisfiable
   *     disjunct, or {@code expr} if {@code name} does not appear in it
   */
  private Expression forgetName(Expression expr, String name) {
    if (!containsName(expr, name)) {
      return expr;
    }
    Expression whenTrue = cofactor(expr, name, true);
    Expression whenFalse = cofactor(expr, name, false);
    boolean whenTrueIsSatisfiable = mightBeSatisfiable(whenTrue);
    boolean whenFalseIsSatisfiable = mightBeSatisfiable(whenFalse);
    if (whenTrueIsSatisfiable && !whenFalseIsSatisfiable) {
      return whenTrue;
    } else if (whenFalseIsSatisfiable && !whenTrueIsSatisfiable) {
      return whenFalse;
    }
    return new BinaryExpr(
        new EnclosedExpr(whenTrue), new EnclosedExpr(whenFalse), BinaryExpr.Operator.OR);
  }

  /**
   * Returns true if {@code name} occurs in {@code expr}.
   *
   * @param expr a JavaParser boolean expression
   * @param name a name
   * @return true if {@code name} occurs in {@code expr}
   */
  private static boolean containsName(Expression expr, String name) {
    return !expr.findAll(NameExpr.class, n -> n.getNameAsString().equals(name)).isEmpty();
  }

  /**
   * Returns true if {@code expr}, or an operand of an operator within it, contains {@code name} and
   * is known to be unsatisfiable. For example, returns true for {@code "(a && !a) || b"} and {@code
   * a}, but false for {@code "(c && !c) || a"} and {@code a}.
   *
   * @param expr a JavaParser boolean expression, simplified by {@link #simplifyBooleanExpression}
   * @param name a name
   * @return true if {@code expr}, or an operand within it, contains {@code name} and is known to be
   *     unsatisfiable
   */
  private boolean hasUnsatisfiableOperandContaining(Expression expr, String name) {
    if (!containsName(expr, name)) {
      return false;
    }
    if (!mightBeSatisfiable(expr)) {
      return true;
    }
    if (expr.isEnclosedExpr()) {
      return hasUnsatisfiableOperandContaining(expr.asEnclosedExpr().getInner(), name);
    } else if (expr.isUnaryExpr()) {
      return hasUnsatisfiableOperandContaining(expr.asUnaryExpr().getExpression(), name);
    } else if (expr.isBinaryExpr()) {
      return hasUnsatisfiableOperandContaining(expr.asBinaryExpr().getLeft(), name)
          || hasUnsatisfiableOperandContaining(expr.asBinaryExpr().getRight(), name);
    }
    return false;
  }

  /**
   * Returns {@code expr[name:=value]}, simplified by {@link #simplifyBooleanExpression}, and with
   * each operand that the substitution made unsatisfiable folded to {@code false} (see {@link
   * #cofactorOfOperand}). For example, for {@code "((a || b) && !b) || c"}, {@code a}, and {@code
   * false}, the result is {@code "c"} rather than {@code "(b && !b) || c"}: the disjunct {@code "(b
   * && !b)"} describes no value, and {@link #isPredicateSubtype} would reject the result because of
   * it. Likewise, an unsatisfiable operand of a conjunction makes the conjunction {@code false},
   * and an unsatisfiable operand of a negation makes the negation {@code true}. An operand that was
   * already unsatisfiable before the substitution, such as one that does not contain {@code name},
   * is retained, as is any contradiction in a predicate that a user wrote. Does not side-effect
   * {@code expr}.
   *
   * @param expr a JavaParser boolean expression
   * @param name a name
   * @param value the literal value to replace {@code name} with
   * @return {@code expr[name:=value]}, simplified, with each operand that the substitution made
   *     unsatisfiable folded to {@code false}
   */
  private Expression cofactor(Expression expr, String name, boolean value) {
    if (!containsName(expr, name)) {
      return simplifyBooleanExpression(expr.clone());
    }
    if (expr.isNameExpr()) {
      // The name is `name`, because expr contains it.
      return new BooleanLiteralExpr(value);
    } else if (expr.isEnclosedExpr()) {
      return simplifyBooleanExpression(
          new EnclosedExpr(cofactor(expr.asEnclosedExpr().getInner(), name, value)));
    } else if (expr.isUnaryExpr()
        && expr.asUnaryExpr().getOperator() == UnaryExpr.Operator.LOGICAL_COMPLEMENT) {
      return simplifyBooleanExpression(
          new UnaryExpr(
              cofactorOfOperand(expr.asUnaryExpr().getExpression(), name, value),
              UnaryExpr.Operator.LOGICAL_COMPLEMENT));
    } else if (expr.isBinaryExpr()) {
      BinaryExpr binary = expr.asBinaryExpr();
      BinaryExpr.Operator op = binary.getOperator();
      if (op == BinaryExpr.Operator.AND || op == BinaryExpr.Operator.OR) {
        // Folding an operand that became unsatisfiable to false removes it from a disjunction and
        // makes a conjunction false.
        Expression left = cofactorOfOperand(binary.getLeft(), name, value);
        Expression right = cofactorOfOperand(binary.getRight(), name, value);
        return simplifyBooleanExpression(new BinaryExpr(left, right, op));
      }
    }
    return simplifyBooleanExpression(substituteName(expr, name, value));
  }

  /**
   * Returns the result of {@link #cofactor} on {@code operand}, or the literal {@code false} if the
   * substitution made {@code operand} unsatisfiable. {@code operand} is an operand of an operator
   * in an expression whose cofactor is being computed. Folding it to {@code false} lets the
   * enclosing expression be simplified, even below a negation. For example, the cofactor of {@code
   * "!(((a || b) && !b) && c)"} for {@code a:=false} is {@code "true"}, rather than {@code "!((b &&
   * !b) && c)"}, an operand of which {@link #isPredicateSubtype} would reject as unsatisfiable.
   *
   * @param operand an operand of an operator
   * @param name a name
   * @param value the literal value to replace {@code name} with
   * @return the cofactor of {@code operand}, or {@code false} if the substitution made {@code
   *     operand} unsatisfiable
   */
  private Expression cofactorOfOperand(Expression operand, String name, boolean value) {
    Expression result = cofactor(operand, name, value);
    return becameUnsatisfiable(operand, result, name) ? new BooleanLiteralExpr(false) : result;
  }

  /**
   * Returns true if {@code after}, which is the result of {@link #cofactor} on {@code before} and
   * {@code name}, is unsatisfiable but {@code before} might be satisfiable.
   *
   * @param before a JavaParser boolean expression
   * @param after the result of substituting a literal for {@code name} in {@code before},
   *     simplified
   * @param name the name that was substituted
   * @return true if the substitution made {@code before} unsatisfiable
   */
  private boolean becameUnsatisfiable(Expression before, Expression after, String name) {
    return containsName(before, name)
        && !mightBeSatisfiable(after)
        && mightBeSatisfiable(simplifyBooleanExpression(before.clone()));
  }

  /**
   * Returns false if {@code expr} is known to be unsatisfiable: no assignment of truth values to
   * names makes it true. Returns true if it is satisfiable, or if it has more than {@link
   * #MAX_NAMES_FOR_IMPLICATION} distinct names, in which case this method does not decide.
   *
   * @param expr a JavaParser boolean expression, simplified by {@link #simplifyBooleanExpression}
   * @return false if {@code expr} is known to be unsatisfiable
   */
  private boolean mightBeSatisfiable(Expression expr) {
    if (expr.isBooleanLiteralExpr()) {
      return expr.asBooleanLiteralExpr().getValue();
    }
    // A simplified expression that is not a literal contains no literal.  Without negation, it is
    // true when every name is true.
    if (expr.findAll(UnaryExpr.class).isEmpty()) {
      return true;
    }
    Set<String> nameSet = new LinkedHashSet<>();
    for (NameExpr name : expr.findAll(NameExpr.class)) {
      nameSet.add(name.getNameAsString());
    }
    if (nameSet.size() > MAX_NAMES_FOR_IMPLICATION) {
      return true;
    }
    List<String> names = new ArrayList<>(nameSet);
    int numEnvironments = 1 << names.size();
    // Bit i of environment is set iff the environment maps the ith name to true.
    for (int environment = 0; environment < numEnvironments; environment++) {
      List<String> trueVariables = new ArrayList<>(names.size());
      for (int i = 0; i < names.size(); i++) {
        if ((environment & (1 << i)) != 0) {
          trueVariables.add(names.get(i));
        }
      }
      try {
        if (evaluateBooleanExpression(expr, trueVariables)) {
          return true;
        }
      } catch (UserError e) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns a copy of {@code expr} in which every occurrence of {@code name} is replaced by the
   * literal {@code value}. Does not side-effect {@code expr}.
   *
   * @param expr a JavaParser boolean expression
   * @param name a name
   * @param value the literal value to replace {@code name} with
   * @return a copy of {@code expr} with {@code name} replaced by {@code value}
   */
  private static Expression substituteName(Expression expr, String name, boolean value) {
    if (expr.isNameExpr() && expr.asNameExpr().getNameAsString().equals(name)) {
      return new BooleanLiteralExpr(value);
    }
    Expression result = expr.clone();
    for (NameExpr occurrence :
        result.findAll(NameExpr.class, n -> n.getNameAsString().equals(name))) {
      occurrence.replace(new BooleanLiteralExpr(value));
    }
    return result;
  }

  /**
   * Simplifies a boolean expression by folding the boolean literals in it. The result either is a
   * boolean literal or contains no boolean literals.
   *
   * <p>The result may share subexpressions with {@code expr}, which may change their parent nodes.
   * Therefore, {@code expr} should not be used after this method returns.
   *
   * @param expr a JavaParser boolean expression
   * @return an expression equivalent to {@code expr}, with its boolean literals folded
   */
  private static Expression simplifyBooleanExpression(Expression expr) {
    if (expr.isEnclosedExpr()) {
      Expression inner = simplifyBooleanExpression(expr.asEnclosedExpr().getInner());
      return inner.isBooleanLiteralExpr() || inner.isNameExpr() ? inner : new EnclosedExpr(inner);
    } else if (expr.isUnaryExpr()
        && expr.asUnaryExpr().getOperator() == UnaryExpr.Operator.LOGICAL_COMPLEMENT) {
      Expression operand = simplifyBooleanExpression(expr.asUnaryExpr().getExpression());
      if (operand.isBooleanLiteralExpr()) {
        return new BooleanLiteralExpr(!operand.asBooleanLiteralExpr().getValue());
      }
      return new UnaryExpr(operand, UnaryExpr.Operator.LOGICAL_COMPLEMENT);
    } else if (expr.isBinaryExpr()) {
      BinaryExpr.Operator op = expr.asBinaryExpr().getOperator();
      if (op != BinaryExpr.Operator.AND && op != BinaryExpr.Operator.OR) {
        return expr;
      }
      // The value of an operand that determines the value of the whole expression.
      boolean dominant = op == BinaryExpr.Operator.OR;
      Expression left = simplifyBooleanExpression(expr.asBinaryExpr().getLeft());
      Expression right = simplifyBooleanExpression(expr.asBinaryExpr().getRight());
      if (left.isBooleanLiteralExpr()) {
        return left.asBooleanLiteralExpr().getValue() == dominant ? left : right;
      }
      if (right.isBooleanLiteralExpr()) {
        return right.asBooleanLiteralExpr().getValue() == dominant ? right : left;
      }
      return new BinaryExpr(left, right, op);
    } else {
      return expr;
    }
  }

  /**
   * Converts the given annotation mirror to a predicate.
   *
   * @param anno an annotation
   * @return the predicate, as a String, that is equivalent to that annotation. Can be the empty
   *     string.
   */
  protected String convertToPredicate(AnnotationMirror anno) {
    if (AnnotationUtils.areSame(anno, bottom)) {
      return "false";
    } else if (isPredicate(anno)) {
      return getPredicateValue(anno);
    } else if (isAccumulatorAnnotation(anno)) {
      List<String> values = getAccumulatedValues(anno);
      StringJoiner sj = new StringJoiner(" && ");
      for (String value : values) {
        sj.add(value);
      }
      return sj.toString();
    } else {
      throw new BugInCF("annotation is not bottom, a predicate, or an accumulator: " + anno);
    }
  }

  /**
   * Returns the predicate that {@code predAnno} holds as its "value" element.
   *
   * @param predAnno a predicate annotation
   * @return the predicate in {@code predAnno}; the empty string if {@code predAnno} has no "value"
   *     element
   */
  private String getPredicateValue(AnnotationMirror predAnno) {
    String result = AnnotationUtils.getElementValueOrNull(predAnno, "value", String.class, false);
    return result == null ? "" : result;
  }

  /**
   * Returns true if anno is a predicate annotation.
   *
   * @param anno an annotation
   * @return true if anno is a predicate annotation
   */
  protected boolean isPredicate(AnnotationMirror anno) {
    return predicate != null && areSameByClass(anno, predicate);
  }
}
