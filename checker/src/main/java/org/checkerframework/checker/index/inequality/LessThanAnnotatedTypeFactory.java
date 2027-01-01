package org.checkerframework.checker.index.inequality;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.util.Elements;
import org.checkerframework.checker.index.BaseAnnotatedTypeFactoryForIndexChecker;
import org.checkerframework.checker.index.OffsetDependentTypesHelper;
import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.LessThanBottom;
import org.checkerframework.checker.index.qual.LessThanUnknown;
import org.checkerframework.checker.index.upperbound.OffsetEquation;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.value.ValueAnnotatedTypeFactory;
import org.checkerframework.common.value.ValueChecker;
import org.checkerframework.common.value.ValueCheckerUtils;
import org.checkerframework.common.value.qual.ArrayLen;
import org.checkerframework.common.value.qual.ArrayLenRange;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.dataflow.expression.BinaryOperation;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.UnaryOperation;
import org.checkerframework.framework.type.ElementQualifierHierarchy;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/** The type factory for the Less Than Checker. */
public class LessThanAnnotatedTypeFactory extends BaseAnnotatedTypeFactoryForIndexChecker {
  /** The @LessThanBottom annotation. */
  private final AnnotationMirror LESS_THAN_BOTTOM =
      AnnotationBuilder.fromClass(elements, LessThanBottom.class);

  /** The @LessThanUnknown annotation. */
  public final AnnotationMirror LESS_THAN_UNKNOWN =
      AnnotationBuilder.fromClass(elements, LessThanUnknown.class);

  /** The LessThan.value argument/element. */
  private final ExecutableElement lessThanValueElement =
      TreeUtils.getMethod(LessThan.class, "value", 0, processingEnv);

  /**
   * Creates a new LessThanAnnotatedTypeFactory.
   *
   * @param checker the type-checker associated with this type factory
   */
  @SuppressWarnings("this-escape")
  public LessThanAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);
    postInit();
  }

  /**
   * Returns the Value Checker's annotated type factory.
   *
   * @return the Value Checker's annotated type factory
   */
  public ValueAnnotatedTypeFactory getValueAnnotatedTypeFactory() {
    return getTypeFactoryOfSubchecker(ValueChecker.class);
  }

  @Override
  protected Set<Class<? extends Annotation>> createSupportedTypeQualifiers() {
    return new LinkedHashSet<>(
        Arrays.asList(LessThan.class, LessThanUnknown.class, LessThanBottom.class));
  }

  @Override
  protected DependentTypesHelper createDependentTypesHelper() {
    // Allows + or - in a @LessThan.
    return new OffsetDependentTypesHelper(this) {
      @Override
      protected @Nullable JavaExpression transform(JavaExpression javaExpr) {
        JavaExpression result = super.transform(javaExpr);
        return result == null ? null : markFloatingPointArithmetic(result);
      }

      @Override
      protected boolean permitsUnrepresentableOffset() {
        // The Less Than Checker compares the text of expressions that it cannot represent.
        return true;
      }
    };
  }

  /**
   * If {@code expression} is floating-point arithmetic, returns it with a unary plus operator
   * applied to it; otherwise, returns {@code expression}. For example, transforms {@code d + 1},
   * where {@code d} is a double, into {@code +(d + 1)}.
   *
   * <p>The unary plus does not change the value. It is a mark that prevents this checker from using
   * algebraic identities, which floating-point arithmetic does not satisfy because it rounds. For
   * example, {@code d + 1 - d} is 0 if {@code d} is 1e20. The mark is needed because an annotation
   * contains strings, which lack type information. Every expression in a {@code @LessThan}
   * annotation should be the result of this method. This method is idempotent even if its result is
   * converted to a string and parsed, because the parser discards a unary plus that does not change
   * the type of its operand.
   *
   * @param expression a Java expression
   * @return an expression with the same value as {@code expression}, marked if it is floating-point
   *     arithmetic
   */
  static JavaExpression markFloatingPointArithmetic(JavaExpression expression) {
    boolean isArithmetic =
        expression instanceof BinaryOperation
            || (expression instanceof UnaryOperation unary
                && unary.getOperationKind() == Tree.Kind.UNARY_MINUS);
    if (isArithmetic && TypesUtils.isFloatingPoint(expression.getType())) {
      return new UnaryOperation(expression.getType(), Tree.Kind.UNARY_PLUS, expression);
    }
    return expression;
  }

  /**
   * Returns true if {@code expression} might have been marked by {@link
   * #markFloatingPointArithmetic}. If so, it is equal only to an expression with the same text.
   *
   * @param expression a Java expression from a {@code @LessThan} annotation
   * @return true if {@code expression} might be floating-point arithmetic
   */
  private static boolean isMarkedFloatingPoint(String expression) {
    // An integral expression can also start with "+", as in "+b" where b is a byte.  Treating it as
    // floating-point only loses precision.
    return expression.startsWith("+");
  }

  @Override
  protected QualifierHierarchy createQualifierHierarchy() {
    return new LessThanQualifierHierarchy(this.getSupportedTypeQualifiers(), elements);
  }

  /** LessThanQualifierHierarchy. */
  class LessThanQualifierHierarchy extends ElementQualifierHierarchy {

    /**
     * Creates a LessThanQualifierHierarchy from the given classes.
     *
     * @param qualifierClasses classes of annotations that are the qualifiers
     * @param elements element utils
     */
    public LessThanQualifierHierarchy(
        Set<Class<? extends Annotation>> qualifierClasses, Elements elements) {
      super(qualifierClasses, elements, LessThanAnnotatedTypeFactory.this);
    }

    @Override
    public boolean isSubtypeQualifiers(AnnotationMirror subAnno, AnnotationMirror superAnno) {
      List<String> subList = getLessThanExpressions(subAnno);
      if (subList == null) {
        return true;
      }
      List<String> superList = getLessThanExpressions(superAnno);
      if (superList == null) {
        return false;
      }

      for (String superExpression : superList) {
        if (!containsExpression(subList, superExpression)) {
          return false;
        }
      }
      return true;
    }

    @Override
    public AnnotationMirror leastUpperBoundQualifiers(AnnotationMirror a1, AnnotationMirror a2) {
      if (isSubtypeQualifiers(a1, a2)) {
        return a2;
      } else if (isSubtypeQualifiers(a2, a1)) {
        return a1;
      }

      List<String> a1List = getLessThanExpressions(a1);
      List<String> a2List = getLessThanExpressions(a2);
      assert a1List != null && a2List != null
          : "@AssumeAssertion(nullness): @LessThanBottom is a subtype of every qualifier";
      a1List.removeIf(expression -> !containsExpression(a2List, expression)); // intersection
      return createLessThanQualifier(a1List);
    }

    @Override
    public AnnotationMirror greatestLowerBoundQualifiers(AnnotationMirror a1, AnnotationMirror a2) {
      if (isSubtypeQualifiers(a1, a2)) {
        return a1;
      } else if (isSubtypeQualifiers(a2, a1)) {
        return a2;
      }

      List<String> a1List = getLessThanExpressions(a1);
      List<String> a2List = getLessThanExpressions(a2);
      if (a1List == null || a2List == null) {
        return LESS_THAN_BOTTOM;
      }
      CollectionsP.adjoinAll(a1List, a2List); // union
      return createLessThanQualifier(a1List);
    }
  }

  /**
   * Returns true if {@code left} is less than {@code right}.
   *
   * @param left the first tree to compare
   * @param right the second tree to compare
   * @return true if left is less than right
   */
  public boolean isLessThan(Tree left, String right) {
    return isLessThan(getLessThanAnnotation(left), right);
  }

  /**
   * Returns true if {@code left} is less than {@code right}.
   *
   * @param left the first value to compare (an annotation)
   * @param right the second value to compare (an expression)
   * @return true if left is less than right
   */
  public boolean isLessThan(AnnotationMirror left, String right) {
    List<String> expressions = getLessThanExpressions(left);
    if (expressions == null) {
      // `left` is @LessThanBottom
      return true;
    }
    return containsExpression(expressions, right);
  }

  /**
   * Returns true if some element of {@code expressions} is equal to {@code expression}, either
   * textually or as an {@link OffsetEquation}. For example, {@code "n + m"} is equal to {@code "m +
   * n"}. Compares floating-point arithmetic only textually.
   *
   * @param expressions a list of Java expressions
   * @param expression a Java expression
   * @return true if some element of {@code expressions} is equal to {@code expression}
   */
  private static boolean containsExpression(List<String> expressions, String expression) {
    if (expressions.contains(expression)) {
      return true;
    }
    if (expressions.isEmpty() || isMarkedFloatingPoint(expression)) {
      return false;
    }
    return containsEquation(expressions, OffsetEquation.createOffsetFromJavaExpression(expression));
  }

  /**
   * Returns true if some element of {@code expressions} is equal to {@code equation}, when parsed
   * as an {@link OffsetEquation}. Returns false if {@code equation} has an error. Ignores elements
   * that are floating-point arithmetic.
   *
   * @param expressions a list of Java expressions
   * @param equation an offset equation
   * @return true if some element of {@code expressions} is equal to {@code equation}
   */
  private static boolean containsEquation(List<String> expressions, OffsetEquation equation) {
    if (equation.hasError()) {
      return false;
    }
    for (String e : expressions) {
      if (!isMarkedFloatingPoint(e)
          && OffsetEquation.createOffsetFromJavaExpression(e).equals(equation)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if {@code smaller < bigger}.
   *
   * @param smaller the first value to compare
   * @param bigger the second value to compare
   * @param path used to parse expression strings
   * @return true if {@code smaller < bigger}, using information from the Value Checker
   */
  public boolean isLessThanByValue(Tree smaller, String bigger, TreePath path) {
    if (isMarkedFloatingPoint(bigger)) {
      // The computation below uses algebraic identities.
      return false;
    }
    Long smallerValue = ValueCheckerUtils.getMaxValue(smaller, getValueAnnotatedTypeFactory());
    if (smallerValue == null) {
      return false;
    }

    OffsetEquation offsetEquation = OffsetEquation.createOffsetFromJavaExpression(bigger);
    if (offsetEquation.hasError()) {
      return false;
    }
    if (offsetEquation.isOnlyInt()) {
      // bigger is an int literal
      return smallerValue < offsetEquation.getIntPart();
    }
    // If bigger is "expression + literal", then smaller < expression + literal
    // can be reduced to smaller - literal < expression + literal - literal
    smallerValue = smallerValue - offsetEquation.getIntPart();
    offsetEquation =
        offsetEquation.copyAdd('-', OffsetEquation.createOffsetForInt(offsetEquation.getIntPart()));

    long minValueOfBigger = getMinValueFromString(offsetEquation.toString(), smaller, path);
    return smallerValue < minValueOfBigger;
  }

  /**
   * Returns the minimum value of {@code expression} at {@code tree}.
   *
   * @param expression the expression whose minimum value to retrieve
   * @param tree where to determine the value
   * @param path the path to {@code tree}
   * @return the minimum value of {@code expression} at {@code tree}
   */
  private long getMinValueFromString(String expression, Tree tree, TreePath path) {
    ValueAnnotatedTypeFactory valueAtypeFactory = getValueAnnotatedTypeFactory();
    JavaExpression expressionJe;
    try {
      expressionJe = valueAtypeFactory.parseJavaExpressionString(expression, path);
    } catch (JavaExpressionParseException e) {
      // Do not report the error.  The argument is an offset equation such as "n + 1", which the
      // parser does not handle, so failing to parse it is not necessarily a user error.
      // Returning the least informative bound is conservative.
      return Long.MIN_VALUE;
    }

    AnnotationMirror intRange =
        valueAtypeFactory.getAnnotationFromJavaExpression(expressionJe, tree, IntRange.class);
    if (intRange != null) {
      return valueAtypeFactory.getRange(intRange).from;
    }
    AnnotationMirror intValue =
        valueAtypeFactory.getAnnotationFromJavaExpression(expressionJe, tree, IntVal.class);
    if (intValue != null) {
      List<Long> possibleValues = valueAtypeFactory.getIntValues(intValue);
      return Collections.min(possibleValues);
    }

    if (expressionJe instanceof FieldAccess fieldAccess) {
      if (fieldAccess.getReceiver().getType().getKind() == TypeKind.ARRAY) {
        // array.length might not be in the store, so check for the length of the array.
        AnnotationMirror arrayRange =
            valueAtypeFactory.getAnnotationFromJavaExpression(
                fieldAccess.getReceiver(), tree, ArrayLenRange.class);
        if (arrayRange != null) {
          return valueAtypeFactory.getRange(arrayRange).from;
        }
        AnnotationMirror arrayLen =
            valueAtypeFactory.getAnnotationFromJavaExpression(expressionJe, tree, ArrayLen.class);
        if (arrayLen != null) {
          List<Integer> possibleValues = valueAtypeFactory.getArrayLength(arrayLen);
          return Collections.min(possibleValues);
        }
        // Even arrays that we know nothing about must have at least zero length.
        return 0;
      }
    }

    return Long.MIN_VALUE;
  }

  /**
   * Returns true if left is less than or equal to right.
   *
   * @param left the first value to compare; its type must not be floating-point, because this
   *     method assumes that {@code left < right + 1} implies {@code left <= right}
   * @param right the second value to compare
   * @return true if left is less than or equal to right
   */
  public boolean isLessThanOrEqual(Tree left, String right) {
    return isLessThanOrEqual(getLessThanAnnotation(left), right);
  }

  /**
   * Returns true if left is less than or equal to right.
   *
   * @param left the first value to compare (an annotation); it must not be from a floating-point
   *     type, because this method assumes that {@code left < right + 1} implies {@code left <=
   *     right}
   * @param right the second value to compare
   * @return true if left is less than or equal to right
   */
  public boolean isLessThanOrEqual(AnnotationMirror left, String right) {
    List<String> expressions = getLessThanExpressions(left);
    if (expressions == null) {
      // left is bottom so it is always less than right.
      return true;
    }
    if (containsExpression(expressions, right)) {
      return true;
    }
    if (isMarkedFloatingPoint(right)) {
      return false;
    }
    // `left < right + 1` implies `left <= right`.  This holds even if adding 1 overflows the int
    // part of the equation, because then `left` is less than a value that is less than `right`.
    OffsetEquation rightEquation = OffsetEquation.createOffsetFromJavaExpression(right);
    return containsEquation(expressions, rightEquation.copyAdd('+', OffsetEquation.ONE));
  }

  /**
   * Returns a sorted, modifiable list of expressions that {@code expression} is less than. If the
   * {@code expression} is annotated with {@link LessThanBottom}, null is returned.
   *
   * @param expression an expression
   * @return expressions that {@code expression} is less than
   */
  public @Nullable List<String> getLessThanExpressions(ExpressionTree expression) {
    return getLessThanExpressions(getLessThanAnnotation(expression));
  }

  /**
   * Returns the annotation in the LessThan hierarchy of the type of {@code tree}. If the type is a
   * type variable or wildcard, returns the annotation on its upper bound.
   *
   * @param tree a tree
   * @return the annotation in the LessThan hierarchy of the type of {@code tree}
   */
  private AnnotationMirror getLessThanAnnotation(Tree tree) {
    return getAnnotationInHierarchyNonNull(getAnnotatedType(tree), LESS_THAN_UNKNOWN);
  }

  /**
   * Creates a less than qualifier given the expressions.
   *
   * <p>If expressions is null, {@link LessThanBottom} is returned. If expressions is empty, {@link
   * LessThanUnknown} is returned. Otherwise, {@code @LessThan(expressions)} is returned.
   *
   * @param expressions a list of expressions
   * @return a @LessThan qualifier with the given arguments
   */
  public AnnotationMirror createLessThanQualifier(@Nullable List<String> expressions) {
    if (expressions == null) {
      return LESS_THAN_BOTTOM;
    } else if (expressions.isEmpty()) {
      return LESS_THAN_UNKNOWN;
    } else {
      AnnotationBuilder builder = new AnnotationBuilder(processingEnv, LessThan.class);
      builder.setValue("value", expressions);
      return builder.build();
    }
  }

  /** Returns {@code @LessThan(expression)}. */
  public AnnotationMirror createLessThanQualifier(String expression) {
    return createLessThanQualifier(Collections.singletonList(expression));
  }

  /**
   * If the annotation is LessThan, returns a new list of the expressions in the annotation. If the
   * annotation is {@link LessThanBottom}, returns null. If the annotation is {@link
   * LessThanUnknown}, returns a new, empty list.
   *
   * @param annotation an annotation from the same hierarchy as LessThan
   * @return the list of expressions in the annotation
   */
  public @Nullable List<String> getLessThanExpressions(AnnotationMirror annotation) {
    if (AnnotationUtils.areSameByName(
        annotation, "org.checkerframework.checker.index.qual.LessThanBottom")) {
      return null;
    } else if (AnnotationUtils.areSameByName(
        annotation, "org.checkerframework.checker.index.qual.LessThanUnknown")) {
      return new ArrayList<>();
    } else {
      // The annotation is @LessThan.
      return AnnotationUtils.getElementValueArray(annotation, lessThanValueElement, String.class);
    }
  }
}
