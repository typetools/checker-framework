package org.checkerframework.common.value;

import com.sun.source.tree.ExpressionTree;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.LongPredicate;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.value.qual.ArrayLen;
import org.checkerframework.common.value.qual.ArrayLenRange;
import org.checkerframework.common.value.qual.StringVal;
import org.checkerframework.common.value.util.NumberMath;
import org.checkerframework.common.value.util.NumberUtils;
import org.checkerframework.common.value.util.Range;
import org.checkerframework.dataflow.analysis.ConditionalTransferResult;
import org.checkerframework.dataflow.analysis.RegularTransferResult;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.BitwiseAndNode;
import org.checkerframework.dataflow.cfg.node.BitwiseComplementNode;
import org.checkerframework.dataflow.cfg.node.BitwiseOrNode;
import org.checkerframework.dataflow.cfg.node.BitwiseXorNode;
import org.checkerframework.dataflow.cfg.node.ConditionalAndNode;
import org.checkerframework.dataflow.cfg.node.ConditionalNotNode;
import org.checkerframework.dataflow.cfg.node.ConditionalOrNode;
import org.checkerframework.dataflow.cfg.node.DoubleLiteralNode;
import org.checkerframework.dataflow.cfg.node.EqualToNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.FloatLiteralNode;
import org.checkerframework.dataflow.cfg.node.FloatingDivisionNode;
import org.checkerframework.dataflow.cfg.node.FloatingRemainderNode;
import org.checkerframework.dataflow.cfg.node.GreaterThanNode;
import org.checkerframework.dataflow.cfg.node.GreaterThanOrEqualNode;
import org.checkerframework.dataflow.cfg.node.IntegerDivisionNode;
import org.checkerframework.dataflow.cfg.node.IntegerLiteralNode;
import org.checkerframework.dataflow.cfg.node.IntegerRemainderNode;
import org.checkerframework.dataflow.cfg.node.LeftShiftNode;
import org.checkerframework.dataflow.cfg.node.LessThanNode;
import org.checkerframework.dataflow.cfg.node.LessThanOrEqualNode;
import org.checkerframework.dataflow.cfg.node.MethodAccessNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.NarrowingConversionNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NotEqualNode;
import org.checkerframework.dataflow.cfg.node.NumericalAdditionNode;
import org.checkerframework.dataflow.cfg.node.NumericalMinusNode;
import org.checkerframework.dataflow.cfg.node.NumericalMultiplicationNode;
import org.checkerframework.dataflow.cfg.node.NumericalPlusNode;
import org.checkerframework.dataflow.cfg.node.NumericalSubtractionNode;
import org.checkerframework.dataflow.cfg.node.SignedRightShiftNode;
import org.checkerframework.dataflow.cfg.node.StringConcatenateNode;
import org.checkerframework.dataflow.cfg.node.StringConversionNode;
import org.checkerframework.dataflow.cfg.node.StringLiteralNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.dataflow.cfg.node.UnsignedRightShiftNode;
import org.checkerframework.dataflow.cfg.node.WideningConversionNode;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.util.NodeUtils;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeKindUtils;
import org.checkerframework.javacutil.TypeSystemError;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/** The transfer class for the Value Checker. */
public class ValueTransfer extends CFTransfer {

  /** The Value type factory. */
  protected final ValueAnnotatedTypeFactory atypeFactory;

  /** The Value qualifier hierarchy. */
  protected final QualifierHierarchy qualHierarchy;

  /** True if -AnonNullStringsConcatenation was passed on the command line. */
  private final boolean nonNullStringsConcatenation;

  /**
   * Creates a new ValueTransfer.
   *
   * @param analysis the corresponding analysis
   */
  public ValueTransfer(CFAbstractAnalysis<CFValue, CFStore, CFTransfer> analysis) {
    super(analysis);
    atypeFactory = (ValueAnnotatedTypeFactory) analysis.getTypeFactory();
    qualHierarchy = atypeFactory.getQualifierHierarchy();
    nonNullStringsConcatenation =
        atypeFactory.getChecker().hasOption("nonNullStringsConcatenation");
  }

  /**
   * Returns a range of possible lengths for an integer from a range, as cast to a String.
   *
   * @param subNode the node whose integer range is converted to a String
   * @param p the transfer input
   * @return the range of possible lengths of the String
   */
  private Range getIntRangeStringLengthRange(Node subNode, TransferInput<CFValue, CFStore> p) {
    Range valueRange = getIntRange(subNode, p);

    // Get lengths of the bounds
    int fromLength = Long.toString(valueRange.from).length();
    int toLength = Long.toString(valueRange.to).length();

    int lowerLength = Math.min(fromLength, toLength);
    // In case the range contains 0, the minimum length is 1 even if both bounds are longer
    if (valueRange.contains(0)) {
      lowerLength = 1;
    }

    int upperLength = Math.max(fromLength, toLength);

    return Range.create(lowerLength, upperLength);
  }

  /**
   * Returns a range of possible lengths for {@code subNode}, as cast to a String.
   *
   * @param subNode some subnode of {@code p}
   * @param p a TransferInput
   * @return a range of possible lengths for {@code subNode}, as cast to a String
   */
  private @Nullable Range getStringLengthRange(Node subNode, TransferInput<CFValue, CFStore> p) {
    CFValue value = p.getValueOfSubNode(subNode);

    AnnotationMirror anno = getValueAnnotation(value);
    if (anno == null) {
      return null;
    }
    String annoName = AnnotationUtils.annotationName(anno);
    if (annoName.equals(ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME)) {
      return atypeFactory.getRange(anno);
    } else if (annoName.equals(ValueAnnotatedTypeFactory.BOTTOMVAL_NAME)) {
      return Range.NOTHING;
    }

    TypeKind subNodeTypeKind = subNode.getType().getKind();

    // handle values converted to string (ints, longs, longs with @IntRange)
    if (subNode instanceof StringConversionNode scn) {
      return getStringLengthRange(scn.getOperand(), p);
    } else if (isIntRange(subNode, p)) {
      return getIntRangeStringLengthRange(subNode, p);
    } else if (subNodeTypeKind == TypeKind.INT) {
      // ints are between 1 and 11 characters long
      return Range.create(1, 11);
    } else if (subNodeTypeKind == TypeKind.LONG) {
      // longs are between 1 and 20 characters long
      return Range.create(1, 20);
    }

    return Range.create(0, Integer.MAX_VALUE);
  }

  /**
   * Returns a list of possible lengths for {@code subNode}, as cast to a String. Returns null if
   * {@code subNode}'s type is top/unknown. Returns an empty list if {@code subNode}'s type is
   * bottom.
   */
  private @Nullable List<Integer> getStringLengths(
      Node subNode, TransferInput<CFValue, CFStore> p) {

    CFValue value = p.getValueOfSubNode(subNode);
    AnnotationMirror anno = getValueAnnotation(value);
    if (anno == null) {
      return null;
    }
    String annoName = AnnotationUtils.annotationName(anno);
    if (annoName.equals(ValueAnnotatedTypeFactory.ARRAYLEN_NAME)) {
      return atypeFactory.getArrayLength(anno);
    } else if (annoName.equals(ValueAnnotatedTypeFactory.BOTTOMVAL_NAME)) {
      return Collections.emptyList();
    }

    TypeKind subNodeTypeKind = subNode.getType().getKind();

    // handle values converted to string (characters, bytes, shorts, ints with @IntRange)
    if (subNode instanceof StringConversionNode scn) {
      return getStringLengths(scn.getOperand(), p);
    } else if (isCharacter(subNode)) {
      // characters always have length 1
      return Collections.singletonList(1);
    } else if (isIntRange(subNode, p)) {
      // Try to get a list of lengths from a range of integer values converted to string.
      // @IntVal is not checked for, because if it is present, we would already have the
      // actual string values.
      Range lengthRange = getIntRangeStringLengthRange(subNode, p);
      return ValueCheckerUtils.getValuesFromRange(lengthRange, Integer.class);
    } else if (subNodeTypeKind == TypeKind.BYTE) {
      // bytes are between 1 and 4 characters long
      return ValueCheckerUtils.getValuesFromRange(Range.create(1, 4), Integer.class);
    } else if (subNodeTypeKind == TypeKind.SHORT) {
      // shorts are between 1 and 6 characters long
      return ValueCheckerUtils.getValuesFromRange(Range.create(1, 6), Integer.class);
    } else {
      return null;
    }
  }

  /**
   * Returns true if converting {@code node} to a string yields a character rather than a number.
   * This is the case if its type is {@code char}, {@code Character}, or a type variable or
   * intersection type whose bound is {@code Character}.
   *
   * @param node a node
   * @return true if {@code node}'s type is {@code char} or unboxes to {@code char}
   */
  private static boolean isCharacter(Node node) {
    return TypeKindUtils.primitiveOrBoxedToTypeKind(node.getType()) == TypeKind.CHAR;
  }

  /**
   * Returns a list of possible values for {@code subNode}, as cast to a String. Returns null if
   * {@code subNode}'s type is top/unknown. Returns an empty list if {@code subNode}'s type is
   * bottom.
   *
   * @param subNode a subNode of p
   * @param p a TransferInput
   * @return a list of possible values for {@code subNode} or null
   */
  private @Nullable List<String> getStringValues(Node subNode, TransferInput<CFValue, CFStore> p) {
    CFValue value = p.getValueOfSubNode(subNode);
    AnnotationMirror anno = getValueAnnotation(value);
    if (anno == null) {
      return null;
    }
    String annoName = AnnotationUtils.annotationName(anno);
    switch (annoName) {
      case ValueAnnotatedTypeFactory.UNKNOWN_NAME -> {
        return null;
      }
      case ValueAnnotatedTypeFactory.BOTTOMVAL_NAME -> {
        return Collections.emptyList();
      }
      case ValueAnnotatedTypeFactory.STRINGVAL_NAME -> {
        return atypeFactory.getStringValues(anno);
      }
      default -> {
        // Do nothing.
      }
    }

    // @IntVal, @IntRange, @DoubleVal, @BoolVal (have to be converted to string)
    List<? extends Object> values;
    if (annoName.equals(ValueAnnotatedTypeFactory.BOOLVAL_NAME)) {
      values = getBooleanValues(subNode, p);
    } else if (isCharacter(subNode)) {
      values = getCharValues(subNode, p);
    } else if (subNode instanceof StringConversionNode scn) {
      return getStringValues(scn.getOperand(), p);
    } else if (isIntRange(subNode, p)) {
      Range range = getIntRange(subNode, p);
      List<Long> longValues = ValueCheckerUtils.getValuesFromRange(range, Long.class);
      values = NumberUtils.castNumbers(subNode.getType(), longValues);
    } else {
      values = getNumericalValues(subNode, p);
    }
    if (values == null) {
      return null;
    }
    List<String> stringValues = CollectionsP.mapList(Object::toString, values);
    // Empty list means bottom value
    return stringValues.isEmpty() ? Collections.singletonList("null") : stringValues;
  }

  /**
   * Creates a @BoolVal CFValue for the given boolean value.
   *
   * @param value the value for the @BoolVal annotation
   * @return a @BoolVal CFValue for the given boolean value
   */
  private CFValue createBooleanCFValue(boolean value) {
    return analysis.createSingleAnnotationValue(
        value ? atypeFactory.BOOLEAN_TRUE : atypeFactory.BOOLEAN_FALSE,
        atypeFactory.types.getPrimitiveType(TypeKind.BOOLEAN));
  }

  /**
   * Returns the unique possible boolean value from @BoolVal. Returns null if that is not the case
   * (including if the CFValue is not @BoolVal).
   *
   * @param value a CFValue
   * @return the boolean if {@code value} represents a single boolean value; otherwise null
   */
  private @Nullable Boolean getBooleanValue(CFValue value) {
    AnnotationMirror boolAnno =
        AnnotationUtils.getAnnotationByName(
            value.getAnnotations(), ValueAnnotatedTypeFactory.BOOLVAL_NAME);
    return atypeFactory.getBooleanValue(boolAnno);
  }

  /**
   * Returns possible boolean values for a node. Returns null if there is no estimate, because the
   * node's value is not @BoolVal.
   *
   * @param subNode the node whose value to obtain
   * @param p the transfer input in which to look up values
   * @return the possible boolean values for the node
   */
  private @Nullable List<Boolean> getBooleanValues(
      Node subNode, TransferInput<CFValue, CFStore> p) {
    CFValue value = p.getValueOfSubNode(subNode);
    AnnotationMirror intAnno =
        AnnotationUtils.getAnnotationByName(
            value.getAnnotations(), ValueAnnotatedTypeFactory.BOOLVAL_NAME);
    return atypeFactory.getBooleanValues(intAnno);
  }

  /**
   * Returns the possible char values of {@code subNode}, from its @IntVal or @IntRange annotation.
   * Returns null if {@code subNode} has neither annotation.
   *
   * @param subNode the node whose possible values are returned
   * @param p the transfer input
   * @return the possible char values of {@code subNode}, or null if they are not known
   */
  private @Nullable List<Character> getCharValues(Node subNode, TransferInput<CFValue, CFStore> p) {
    CFValue value = p.getValueOfSubNode(subNode);
    AnnotationMirror intAnno;

    intAnno =
        AnnotationUtils.getAnnotationByName(
            value.getAnnotations(), ValueAnnotatedTypeFactory.INTVAL_NAME);
    if (intAnno != null) {
      return atypeFactory.getCharValues(intAnno);
    }

    if (atypeFactory.isIntRange(value.getAnnotations())) {
      intAnno =
          qualHierarchy.findAnnotationInHierarchy(value.getAnnotations(), atypeFactory.UNKNOWNVAL);
      Range range = atypeFactory.getRange(intAnno);
      return ValueCheckerUtils.getValuesFromRange(range, Character.class);
    }

    return null;
  }

  private AnnotationMirror getValueAnnotation(Node subNode, TransferInput<CFValue, CFStore> p) {
    CFValue value = p.getValueOfSubNode(subNode);
    return getValueAnnotation(value);
  }

  /**
   * Extracts the Value Checker annotation from a CFValue object.
   *
   * @param cfValue a CFValue object
   * @return the Value Checker annotation within cfValue
   */
  private AnnotationMirror getValueAnnotation(CFValue cfValue) {
    return qualHierarchy.findAnnotationInHierarchy(
        cfValue.getAnnotations(), atypeFactory.UNKNOWNVAL);
  }

  /**
   * Returns a list of possible values, or null if no estimate is available and any value is
   * possible.
   *
   * @param subNode the node whose value to look up
   * @param p where to look up
   * @return the possible values for the node
   */
  private @Nullable List<? extends Number> getNumericalValues(
      Node subNode, TransferInput<CFValue, CFStore> p) {
    CFValue value = p.getValueOfSubNode(subNode);
    // Because of crash when using `-Acfgviz=...,verbose`. TODO: fix.
    if (value == null) {
      return null;
    }
    AnnotationMirror valueAnno = getValueAnnotation(value);
    return getNumericalValues(subNode.getType(), valueAnno);
  }

  /**
   * Returns the numerical values in valueAnno, cast to the given type.
   *
   * @param type a numeric type
   * @param valueAnno annotation mirror
   * @return the numerical values in valueAnno, cast to {@code type}
   */
  private @Nullable List<? extends Number> getNumericalValues(
      TypeMirror type, AnnotationMirror valueAnno) {

    if (valueAnno == null
        || AnnotationUtils.areSameByName(valueAnno, ValueAnnotatedTypeFactory.UNKNOWN_NAME)) {
      return null;
    } else if (AnnotationUtils.areSameByName(valueAnno, ValueAnnotatedTypeFactory.BOTTOMVAL_NAME)) {
      return Collections.emptyList();
    }
    List<? extends Number> values;
    if (AnnotationUtils.areSameByName(valueAnno, ValueAnnotatedTypeFactory.INTVAL_NAME)) {
      values = atypeFactory.getIntValues(valueAnno);
    } else if (AnnotationUtils.areSameByName(valueAnno, ValueAnnotatedTypeFactory.DOUBLEVAL_NAME)) {
      values = atypeFactory.getDoubleValues(valueAnno);
    } else {
      return null;
    }
    return NumberUtils.castNumbers(type, values);
  }

  /**
   * Gets possible integer range from annotation.
   *
   * @param subNode the node whose range is returned
   * @param p the transfer input
   * @return the possible integer range of the node
   */
  private Range getIntRange(Node subNode, TransferInput<CFValue, CFStore> p) {
    AnnotationMirror val = getValueAnnotation(subNode, p);
    return getIntRangeFromAnnotation(subNode, val);
  }

  /**
   * Returns the {@link Range} object corresponding to the annotation {@code val} cast to the type
   * of {@code node}.
   *
   * @param node a node
   * @param val annotation mirror
   * @return the {@link Range} object corresponding to the annotation {@code val} cast to the type
   *     of {@code node}
   */
  private Range getIntRangeFromAnnotation(Node node, AnnotationMirror val) {
    Range range;
    if (val == null || AnnotationUtils.areSameByName(val, ValueAnnotatedTypeFactory.UNKNOWN_NAME)) {
      range = Range.EVERYTHING;
    } else if (atypeFactory.isIntRange(val)) {
      range = atypeFactory.getRange(val);
    } else if (AnnotationUtils.areSameByName(val, ValueAnnotatedTypeFactory.INTVAL_NAME)) {
      List<Long> values = atypeFactory.getIntValues(val);
      range = ValueCheckerUtils.getRangeFromValues(values);
    } else if (AnnotationUtils.areSameByName(val, ValueAnnotatedTypeFactory.DOUBLEVAL_NAME)) {
      range = getRangeFromDoubleValues(atypeFactory.getDoubleValues(val));
    } else if (AnnotationUtils.areSameByName(val, ValueAnnotatedTypeFactory.BOTTOMVAL_NAME)) {
      return Range.NOTHING;
    } else {
      range = Range.EVERYTHING;
    }
    return NumberUtils.castRange(node.getType(), range);
  }

  /**
   * Returns the smallest range of integers that contains every value in the given list, or {@link
   * Range#EVERYTHING} if the list contains NaN. For example, the range for the list {@code [-0.5,
   * 2.0]} is {@code [-1, 2]}.
   *
   * <p>No range of integers contains NaN, and a range that omitted NaN would make refinements
   * unsound: if {@code d} is NaN, then {@code i != d} is true even if {@code i} equals every other
   * value of {@code d}.
   *
   * <p>No range of integers contains a value that lies beyond a bound of {@code long}, such as an
   * infinity or 1e19, either. The result represents such a value by that bound, such as {@link
   * Long#MAX_VALUE} for 1e19.
   *
   * @param values a list of floating-point values
   * @return the smallest range of integers that contains every value in {@code values}, where each
   *     value beyond a bound of {@code long} is represented by that bound; or {@link
   *     Range#EVERYTHING} if {@code values} contains NaN
   */
  private static Range getRangeFromDoubleValues(List<Double> values) {
    if (values.isEmpty()) {
      return Range.NOTHING;
    }
    double min = Double.POSITIVE_INFINITY;
    double max = Double.NEGATIVE_INFINITY;
    for (double value : values) {
      if (Double.isNaN(value)) {
        return Range.EVERYTHING;
      }
      min = Math.min(min, value);
      max = Math.max(max, value);
    }
    return Range.create((long) Math.floor(min), (long) Math.ceil(max));
  }

  /**
   * Returns the range of a comparison operand, for use as a bound in a non-strict comparison
   * ({@code <=} or {@code >=}) that refines the other operand. If {@code anno} is a {@code
   * DoubleVal} annotation and {@code refinedNode} has an integral value, then the upper bound is
   * the floor of the greatest value, or the lower bound is the ceiling of the least value. For
   * example, for an int {@code i}, {@code i <= 5.5} implies {@code i <= 5}. Otherwise, returns
   * {@code range}.
   *
   * @param range the range of the bounding operand, as returned by {@link
   *     #getIntRangeFromAnnotation}
   * @param anno the Value Checker annotation of the bounding operand
   * @param refinedNode the operand that the comparison refines
   * @param upper true to tighten the upper bound, false to tighten the lower bound
   * @return {@code range}, with a tighter upper or lower bound if {@code refinedNode} is integral
   */
  private Range integralBound(Range range, AnnotationMirror anno, Node refinedNode, boolean upper) {
    if (range.isNothing()
        || !AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.DOUBLEVAL_NAME)) {
      return range;
    }
    // A comparison of an integral value with a floating-point value widens the integral value.
    // JavaExpression.fromNode ignores the widening conversion.
    if (!TypesUtils.isIntegralPrimitiveOrBoxed(JavaExpression.fromNode(refinedNode).getType())) {
      return range;
    }
    List<Double> values = atypeFactory.getDoubleValues(anno);
    if (values.isEmpty()) {
      return range;
    }
    double bound = upper ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
    for (Double value : values) {
      double v = value;
      if (!Double.isFinite(v)) {
        return range;
      }
      bound = upper ? Math.max(bound, v) : Math.min(bound, v);
    }
    // A double to long conversion saturates at Long.MIN_VALUE and Long.MAX_VALUE.
    if (upper) {
      long to = Math.min(range.to, (long) Math.floor(bound));
      return to >= range.from ? Range.create(range.from, to) : range;
    } else {
      long from = Math.max(range.from, (long) Math.ceil(bound));
      return from <= range.to ? Range.create(from, range.to) : range;
    }
  }

  /**
   * Returns true if subNode is annotated with {@code @IntRange}.
   *
   * @param subNode subNode of {@code p}
   * @param p a TransferInput
   * @return true if this subNode is annotated with {@code @IntRange}
   */
  private boolean isIntRange(Node subNode, TransferInput<CFValue, CFStore> p) {
    CFValue value = p.getValueOfSubNode(subNode);
    try {
      return atypeFactory.isIntRange(value.getAnnotations());
    } catch (Exception e) {
      // Because of crash when using `-Acfgviz=...,verbose`. TODO: fix.
      return false;
    }
  }

  /**
   * Returns true if {@code node} has an integral type and {@code anno} is {@code @UnknownVal}.
   *
   * @param node a node
   * @param anno annotation mirror
   * @return true if node is annotated with {@code @UnknownVal} and it is an integral type
   */
  private boolean isIntegralUnknownVal(Node node, AnnotationMirror anno) {
    return AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.UNKNOWN_NAME)
        && TypesUtils.isIntegralPrimitive(node.getType());
  }

  /**
   * Returns true if this node is annotated with {@code @IntRange} or {@code @UnknownVal}.
   *
   * @param node the node to inspect
   * @param p storage
   * @return true if this node is annotated with {@code @IntRange} or {@code @UnknownVal}
   */
  private boolean isIntRangeOrIntegralUnknownVal(Node node, TransferInput<CFValue, CFStore> p) {
    if (isIntRange(node, p)) {
      return true;
    }
    CFValue cfValue = p.getValueOfSubNode(node);
    // Because of crash when using `-Acfgviz=...,verbose`. TODO: fix.
    if (cfValue == null) {
      return false;
    }
    return isIntegralUnknownVal(node, getValueAnnotation(cfValue));
  }

  /**
   * Creates a new boolean transfer result based on the original result and the new annotation.
   *
   * @param thenStore the then store for the result
   * @param elseStore the else store for the result
   * @param booleanValues the possible values that the result might evaluate to
   * @param underlyingType the (boolean) result type. This is always boolean; it is an argument
   *     because there is no easy way to get a TypeMirror for a specific type.
   * @return a transfer result like {@code result}, but permitting only the given boolean values
   */
  private TransferResult<CFValue, CFStore> createNewResultBoolean(
      CFStore thenStore,
      CFStore elseStore,
      List<Boolean> booleanValues,
      TypeMirror underlyingType) {
    AnnotationMirror boolVal = atypeFactory.createBooleanAnnotation(booleanValues);
    CFValue newResultValue = analysis.createSingleAnnotationValue(boolVal, underlyingType);
    if (elseStore != null) {
      return new ConditionalTransferResult<>(newResultValue, thenStore, elseStore);
    } else {
      return new RegularTransferResult<>(newResultValue, thenStore);
    }
  }

  @Override
  public TransferResult<CFValue, CFStore> visitFieldAccess(
      FieldAccessNode node, TransferInput<CFValue, CFStore> in) {

    TransferResult<CFValue, CFStore> result = super.visitFieldAccess(node, in);
    refineArrayAtLengthAccess(node, result.getRegularStore());
    return result;
  }

  @Override
  public TransferResult<CFValue, CFStore> visitMethodInvocation(
      MethodInvocationNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> result = super.visitMethodInvocation(n, p);
    refineAtLengthInvocation(n, result.getRegularStore());
    return result;
  }

  /**
   * If array.length is encountered, transforms its @IntVal annotation into an @ArrayLen annotation
   * for array.
   */
  private void refineArrayAtLengthAccess(FieldAccessNode arrayLengthNode, CFStore store) {
    if (!NodeUtils.isArrayLengthFieldAccess(arrayLengthNode)) {
      return;
    }

    refineAtLengthAccess(arrayLengthNode, arrayLengthNode.getReceiver(), store);
  }

  /**
   * If length method is invoked for a sequence, transforms its @IntVal annotation into an @ArrayLen
   * annotation.
   *
   * @param lengthNode the length method invocation node
   * @param store the Checker Framework store
   */
  private void refineAtLengthInvocation(MethodInvocationNode lengthNode, CFStore store) {
    if (atypeFactory
        .getMethodIdentifier()
        .isStringLengthMethod(lengthNode.getTarget().getMethod())) {
      MethodAccessNode methodAccessNode = lengthNode.getTarget();
      refineAtLengthAccess(lengthNode, methodAccessNode.getReceiver(), store);
    } else if (atypeFactory
        .getMethodIdentifier()
        .isArrayGetLengthMethod(lengthNode.getTarget().getMethod())) {
      Node node = lengthNode.getArguments().get(0);
      refineAtLengthAccess(lengthNode, node, store);
    }
  }

  /**
   * Gets a value checker annotation relevant for an array or a string.
   *
   * @param arrayOrStringNode the node whose annotation to return
   * @return the value checker annotation for the array or string
   */
  private AnnotationMirror getArrayOrStringAnnotation(Node arrayOrStringNode) {
    AnnotationMirror arrayOrStringAnno =
        atypeFactory.getAnnotationMirror(arrayOrStringNode.getTree(), StringVal.class);
    if (arrayOrStringAnno == null) {
      arrayOrStringAnno =
          atypeFactory.getAnnotationMirror(arrayOrStringNode.getTree(), ArrayLen.class);
    }
    if (arrayOrStringAnno == null) {
      arrayOrStringAnno =
          atypeFactory.getAnnotationMirror(arrayOrStringNode.getTree(), ArrayLenRange.class);
    }

    return arrayOrStringAnno;
  }

  /**
   * Transforms @IntVal or @IntRange annotations of an array or string length into an @ArrayLen
   * or @ArrayLenRange annotation for the array or string.
   *
   * @param lengthNode an invocation of method {@code length} or an access of the {@code length}
   *     field
   * @param receiverNode the receiver of {@code lengthNode}
   * @param store the store to update
   */
  private void refineAtLengthAccess(Node lengthNode, Node receiverNode, CFStore store) {
    JavaExpression lengthExpr = JavaExpression.fromNode(lengthNode);

    // If the expression is not representable (for example if String.length() for some reason is
    // not marked @Pure, then do not refine.
    if (lengthExpr instanceof Unknown) {
      return;
    }

    CFValue value = store.getValue(lengthExpr);
    if (value == null) {
      return;
    }

    AnnotationMirror lengthAnno = getValueAnnotation(value);
    if (lengthAnno == null) {
      return;
    }
    JavaExpression receiverJE = JavaExpression.fromNode(receiverNode);
    if (AnnotationUtils.areSameByName(lengthAnno, ValueAnnotatedTypeFactory.BOTTOMVAL_NAME)) {
      // If the length is bottom, then this is dead code, so the receiver type
      // should also be bottom.
      store.insertValue(receiverJE, lengthAnno);
      return;
    }

    RangeOrListOfValues rolv;
    if (atypeFactory.isIntRange(lengthAnno)) {
      rolv = new RangeOrListOfValues(atypeFactory.getRange(lengthAnno));
    } else if (AnnotationUtils.areSameByName(lengthAnno, ValueAnnotatedTypeFactory.INTVAL_NAME)) {
      List<Long> lengthValues = atypeFactory.getIntValues(lengthAnno);
      rolv = new RangeOrListOfValues(RangeOrListOfValues.convertLongsToInts(lengthValues));
    } else {
      return;
    }
    AnnotationMirror newRecAnno = rolv.createAnnotation(atypeFactory);
    AnnotationMirror oldRecAnno = getArrayOrStringAnnotation(receiverNode);

    AnnotationMirror combinedRecAnno;
    // If the receiver doesn't have an @ArrayLen annotation, use the new annotation.
    // If it does have an annotation, combine the facts known about the receiver
    // with the facts known about its length using GLB.
    if (oldRecAnno == null) {
      combinedRecAnno = newRecAnno;
    } else {
      TypeMirror receiverTM = receiverJE.getType();
      combinedRecAnno =
          qualHierarchy.greatestLowerBoundShallow(oldRecAnno, receiverTM, newRecAnno, receiverTM);
    }
    store.insertValue(receiverJE, combinedRecAnno);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitStringConcatenate(
      StringConcatenateNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> result = super.visitStringConcatenate(n, p);
    return stringConcatenation(n.getLeftOperand(), n.getRightOperand(), p, result);
  }

  /**
   * Calculates possible lengths of a result of string concatenation of strings with known lengths.
   */
  private List<Integer> calculateLengthAddition(
      List<Integer> leftLengths, List<Integer> rightLengths) {
    List<Integer> result = new ArrayList<>(leftLengths.size() * rightLengths.size());

    for (int left : leftLengths) {
      for (int right : rightLengths) {
        long resultLength = (long) left + right;
        // Lengths not fitting into int are not allowed
        if (resultLength <= Integer.MAX_VALUE) {
          result.add((int) resultLength);
        }
      }
    }

    return result;
  }

  /**
   * Calculates a range of possible lengths of a result of string concatenation of strings with
   * known ranges of lengths.
   */
  private Range calculateLengthRangeAddition(Range leftLengths, Range rightLengths) {
    return leftLengths.plus(rightLengths).intersect(Range.INT_EVERYTHING);
  }

  /**
   * Returns true if the passed node is nullable. This superficial check assumes that every node is
   * nullable unless it is a primitive, String literal, or compile-time constant.
   *
   * @param node the node to test
   * @return false if the node's run-time value can't be null; true if the node's run-time value
   *     might be null, or if this method is not precise enough
   */
  private boolean isNullable(Node node) {
    if (node instanceof StringConversionNode scn) {
      if (scn.getOperand().getType().getKind().isPrimitive()) {
        return false;
      }
    } else if (node instanceof StringLiteralNode) {
      return false;
    } else if (node instanceof StringConcatenateNode) {
      return false;
    }

    Element element = TreeUtils.elementFromTree((ExpressionTree) node.getTree());
    return !ElementUtils.isCompileTimeConstant(element);
  }

  /** Creates an annotation for a result of string concatenation. */
  private AnnotationMirror createAnnotationForStringConcatenation(
      Node leftOperand, Node rightOperand, TransferInput<CFValue, CFStore> p) {

    // Try using sets of string values
    List<String> leftValues = getStringValues(leftOperand, p);
    List<String> rightValues = getStringValues(rightOperand, p);

    if (leftValues != null && rightValues != null) {
      // Both operands have known string values, compute set of results
      if (!nonNullStringsConcatenation) {
        if (isNullable(leftOperand)) {
          leftValues = CollectionsP.append(leftValues, "null");
        }
        if (isNullable(rightOperand)) {
          rightValues = CollectionsP.append(rightValues, "null");
        }
      } else {
        if (leftOperand instanceof StringConversionNode scn
            && scn.getOperand().getType().getKind() == TypeKind.NULL) {
          leftValues = CollectionsP.append(leftValues, "null");
        }
        if (rightOperand instanceof StringConversionNode scn
            && scn.getOperand().getType().getKind() == TypeKind.NULL) {
          rightValues = CollectionsP.append(rightValues, "null");
        }
      }

      List<String> concatValues = new ArrayList<>(leftValues.size() * rightValues.size());
      for (String left : leftValues) {
        for (String right : rightValues) {
          concatValues.add(left + right);
        }
      }
      return atypeFactory.createStringAnnotation(concatValues);
    }

    // Try using sets of lengths
    List<Integer> leftLengths =
        leftValues != null
            ? ValueCheckerUtils.getLengthsForStringValues(leftValues)
            : getStringLengths(leftOperand, p);
    List<Integer> rightLengths =
        rightValues != null
            ? ValueCheckerUtils.getLengthsForStringValues(rightValues)
            : getStringLengths(rightOperand, p);

    if (leftLengths != null && rightLengths != null) {
      // Both operands have known lengths, compute set of result lengths
      if (!nonNullStringsConcatenation) {
        if (isNullable(leftOperand)) {
          leftLengths = new ArrayList<>(leftLengths);
          leftLengths.add(4); // "null"
        }
        if (isNullable(rightOperand)) {
          rightLengths = new ArrayList<>(rightLengths);
          rightLengths.add(4); // "null"
        }
      }
      List<Integer> concatLengths = calculateLengthAddition(leftLengths, rightLengths);
      return atypeFactory.createArrayLenAnnotation(concatLengths);
    }

    // Try using ranges of lengths
    Range leftLengthRange =
        leftLengths != null
            ? ValueCheckerUtils.getRangeFromValues(leftLengths)
            : getStringLengthRange(leftOperand, p);
    Range rightLengthRange =
        rightLengths != null
            ? ValueCheckerUtils.getRangeFromValues(rightLengths)
            : getStringLengthRange(rightOperand, p);

    if (leftLengthRange != null && rightLengthRange != null) {
      // Both operands have a length from a known range, compute a range of result lengths
      if (!nonNullStringsConcatenation) {
        if (isNullable(leftOperand)) {
          leftLengthRange = leftLengthRange.union(Range.create(4, 4)); // "null"
        }
        if (isNullable(rightOperand)) {
          rightLengthRange = rightLengthRange.union(Range.create(4, 4)); // "null"
        }
      }
      Range concatLengthRange = calculateLengthRangeAddition(leftLengthRange, rightLengthRange);
      return atypeFactory.createArrayLenRangeAnnotation(concatLengthRange);
    }

    return atypeFactory.UNKNOWNVAL;
  }

  public TransferResult<CFValue, CFStore> stringConcatenation(
      Node leftOperand,
      Node rightOperand,
      TransferInput<CFValue, CFStore> p,
      TransferResult<CFValue, CFStore> result) {
    AnnotationMirror resultAnno =
        createAnnotationForStringConcatenation(leftOperand, rightOperand, p);
    return recreateTransferResult(resultAnno, result);
  }

  /** Binary operations that are analyzed by the value checker. */
  enum NumericalBinaryOps {
    ADDITION,
    SUBTRACTION,
    DIVISION,
    REMAINDER,
    MULTIPLICATION,
    SHIFT_LEFT,
    SIGNED_SHIFT_RIGHT,
    UNSIGNED_SHIFT_RIGHT,
    BITWISE_AND,
    BITWISE_OR,
    BITWISE_XOR;
  }

  /**
   * Returns the refined annotation after a numerical binary operation.
   *
   * @param leftNode the node that represents the left operand
   * @param rightNode the node that represents the right operand
   * @param op the operator type
   * @param p the transfer input
   * @return the result annotation mirror
   */
  private AnnotationMirror calculateNumericalBinaryOp(
      Node leftNode, Node rightNode, NumericalBinaryOps op, TransferInput<CFValue, CFStore> p) {
    if (!isIntRangeOrIntegralUnknownVal(leftNode, p)
        && !isIntRangeOrIntegralUnknownVal(rightNode, p)) {
      List<Number> resultValues = calculateValuesBinaryOp(leftNode, rightNode, op, p);
      return atypeFactory.createNumberAnnotationMirror(resultValues);
    } else {
      Range resultRange = calculateRangeBinaryOp(leftNode, rightNode, op, p);
      return atypeFactory.createIntRangeAnnotation(resultRange);
    }
  }

  /**
   * Calculates the result range after a binary operation between two numerical type nodes.
   *
   * @param leftNode the left operand
   * @param rightNode the right operand
   * @param op the binary operation
   * @param p the transfer input
   * @return the range of the result of the operation
   */
  private Range calculateRangeBinaryOp(
      Node leftNode, Node rightNode, NumericalBinaryOps op, TransferInput<CFValue, CFStore> p) {
    if (TypesUtils.isIntegralPrimitive(leftNode.getType())
        && TypesUtils.isIntegralPrimitive(rightNode.getType())) {
      Range leftRange = getIntRange(leftNode, p);
      Range rightRange = getIntRange(rightNode, p);
      Range resultRange =
          switch (op) {
            case ADDITION -> leftRange.plus(rightRange);
            case SUBTRACTION -> leftRange.minus(rightRange);
            case MULTIPLICATION -> leftRange.times(rightRange);
            case DIVISION -> leftRange.divide(rightRange);
            case REMAINDER -> leftRange.remainder(rightRange);
            case SHIFT_LEFT -> leftRange.shiftLeft(rightRange);
            case SIGNED_SHIFT_RIGHT -> leftRange.signedShiftRight(rightRange);
            case UNSIGNED_SHIFT_RIGHT -> leftRange.unsignedShiftRight(rightRange);
            case BITWISE_AND -> leftRange.bitwiseAnd(rightRange);
            case BITWISE_OR -> leftRange.bitwiseOr(rightRange);
            case BITWISE_XOR -> leftRange.bitwiseXor(rightRange);
            default -> throw new TypeSystemError("ValueTransfer: unsupported operation: " + op);
          };
      // Any integral type with less than 32 bits would be promoted to 32-bit int type during
      // operations.
      return leftNode.getType().getKind() == TypeKind.LONG
              || rightNode.getType().getKind() == TypeKind.LONG
          ? resultRange
          : resultRange.intRange();
    } else {
      return Range.EVERYTHING;
    }
  }

  /**
   * Calculates the possible values after a binary operation between two numerical type nodes.
   *
   * @param leftNode the left operand
   * @param rightNode the right operand
   * @param op the binary operation
   * @param p the transfer input
   * @return the possible values of the result of the operation, or null if they are not known
   */
  private @Nullable List<Number> calculateValuesBinaryOp(
      Node leftNode, Node rightNode, NumericalBinaryOps op, TransferInput<CFValue, CFStore> p) {
    List<? extends Number> lefts = getNumericalValues(leftNode, p);
    List<? extends Number> rights = getNumericalValues(rightNode, p);
    if (lefts == null || rights == null) {
      return null;
    }
    List<Number> resultValues = new ArrayList<>(lefts.size() * rights.size());
    for (Number left : lefts) {
      NumberMath nmLeft = NumberMath.getNumberMath(left);
      for (Number right : rights) {
        switch (op) {
          case ADDITION -> resultValues.add(nmLeft.plus(right));
          case DIVISION -> {
            Number result = nmLeft.divide(right);
            if (result != null) {
              resultValues.add(result);
            }
          }
          case MULTIPLICATION -> resultValues.add(nmLeft.times(right));
          case REMAINDER -> {
            Number resultR = nmLeft.remainder(right);
            if (resultR != null) {
              resultValues.add(resultR);
            }
          }
          case SUBTRACTION -> resultValues.add(nmLeft.minus(right));
          case SHIFT_LEFT -> resultValues.add(nmLeft.shiftLeft(right));
          case SIGNED_SHIFT_RIGHT -> resultValues.add(nmLeft.signedShiftRight(right));
          case UNSIGNED_SHIFT_RIGHT -> resultValues.add(nmLeft.unsignedShiftRight(right));
          case BITWISE_AND -> resultValues.add(nmLeft.bitwiseAnd(right));
          case BITWISE_OR -> resultValues.add(nmLeft.bitwiseOr(right));
          case BITWISE_XOR -> resultValues.add(nmLeft.bitwiseXor(right));
          default -> throw new TypeSystemError("ValueTransfer: unsupported operation: " + op);
        }
      }
    }
    return resultValues;
  }

  @Override
  public TransferResult<CFValue, CFStore> visitNumericalAddition(
      NumericalAdditionNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitNumericalAddition(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.ADDITION, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitNumericalSubtraction(
      NumericalSubtractionNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitNumericalSubtraction(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.SUBTRACTION, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitNumericalMultiplication(
      NumericalMultiplicationNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitNumericalMultiplication(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.MULTIPLICATION, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitIntegerDivision(
      IntegerDivisionNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitIntegerDivision(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.DIVISION, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitFloatingDivision(
      FloatingDivisionNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitFloatingDivision(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.DIVISION, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitIntegerRemainder(
      IntegerRemainderNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitIntegerRemainder(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.REMAINDER, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitFloatingRemainder(
      FloatingRemainderNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitFloatingRemainder(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.REMAINDER, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitLeftShift(
      LeftShiftNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitLeftShift(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.SHIFT_LEFT, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitSignedRightShift(
      SignedRightShiftNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitSignedRightShift(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.SIGNED_SHIFT_RIGHT, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitUnsignedRightShift(
      UnsignedRightShiftNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitUnsignedRightShift(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.UNSIGNED_SHIFT_RIGHT, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitBitwiseAnd(
      BitwiseAndNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitBitwiseAnd(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.BITWISE_AND, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitBitwiseOr(
      BitwiseOrNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitBitwiseOr(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.BITWISE_OR, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitBitwiseXor(
      BitwiseXorNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitBitwiseXor(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalBinaryOp(
            n.getLeftOperand(), n.getRightOperand(), NumericalBinaryOps.BITWISE_XOR, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  /** Unary operations that are analyzed by the value checker. */
  enum NumericalUnaryOps {
    PLUS,
    MINUS,
    BITWISE_COMPLEMENT;
  }

  /**
   * Returns the refined annotation after a numerical unary operation.
   *
   * @param operand the node that represents the operand
   * @param op the operator type
   * @param p the transfer input
   * @return the result annotation mirror
   */
  private AnnotationMirror calculateNumericalUnaryOp(
      Node operand, NumericalUnaryOps op, TransferInput<CFValue, CFStore> p) {
    if (!isIntRange(operand, p)) {
      List<Number> resultValues = calculateValuesUnaryOp(operand, op, p);
      return atypeFactory.createNumberAnnotationMirror(resultValues);
    } else {
      Range resultRange = calculateRangeUnaryOp(operand, op, p);
      return atypeFactory.createIntRangeAnnotation(resultRange);
    }
  }

  /**
   * Calculates the result range after a unary operation of a numerical type node.
   *
   * @param operand the node that represents the operand
   * @param op the operator type
   * @param p the transfer input
   * @return the result range
   */
  private Range calculateRangeUnaryOp(
      Node operand, NumericalUnaryOps op, TransferInput<CFValue, CFStore> p) {
    if (TypesUtils.isIntegralPrimitive(operand.getType())) {
      Range range = getIntRange(operand, p);
      Range resultRange =
          switch (op) {
            case PLUS -> range.unaryPlus();
            case MINUS -> range.unaryMinus();
            case BITWISE_COMPLEMENT -> range.bitwiseComplement();
            default -> throw new TypeSystemError("ValueTransfer: unsupported operation: " + op);
          };
      // Any integral type with less than 32 bits would be promoted to 32-bit int type during
      // operations.
      return operand.getType().getKind() == TypeKind.LONG ? resultRange : resultRange.intRange();
    } else {
      return Range.EVERYTHING;
    }
  }

  /**
   * Calculates the possible values after a unary operation of a numerical type node.
   *
   * @param operand the operand
   * @param op the unary operation
   * @param p the transfer input
   * @return the possible values of the result of the operation, or null if they are not known
   */
  private @Nullable List<Number> calculateValuesUnaryOp(
      Node operand, NumericalUnaryOps op, TransferInput<CFValue, CFStore> p) {
    List<? extends Number> lefts = getNumericalValues(operand, p);
    if (lefts == null) {
      return null;
    }
    List<Number> resultValues = new ArrayList<>(lefts.size());
    for (Number left : lefts) {
      NumberMath nmLeft = NumberMath.getNumberMath(left);
      switch (op) {
        case PLUS -> resultValues.add(nmLeft.unaryPlus());
        case MINUS -> resultValues.add(nmLeft.unaryMinus());
        case BITWISE_COMPLEMENT -> resultValues.add(nmLeft.bitwiseComplement());
        default -> throw new TypeSystemError("ValueTransfer: unsupported operation: " + op);
      }
    }
    return resultValues;
  }

  @Override
  public TransferResult<CFValue, CFStore> visitNumericalMinus(
      NumericalMinusNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitNumericalMinus(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalUnaryOp(n.getOperand(), NumericalUnaryOps.MINUS, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitNumericalPlus(
      NumericalPlusNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitNumericalPlus(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalUnaryOp(n.getOperand(), NumericalUnaryOps.PLUS, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitBitwiseComplement(
      BitwiseComplementNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitBitwiseComplement(n, p);
    AnnotationMirror resultAnno =
        calculateNumericalUnaryOp(n.getOperand(), NumericalUnaryOps.BITWISE_COMPLEMENT, p);
    return recreateTransferResult(resultAnno, transferResult);
  }

  enum ComparisonOperators {
    EQUAL,
    NOT_EQUAL,
    GREATER_THAN,
    GREATER_THAN_EQ,
    LESS_THAN,
    LESS_THAN_EQ;
  }

  private @Nullable List<Boolean> calculateBinaryComparison(
      Node leftNode,
      CFValue leftValue,
      Node rightNode,
      CFValue rightValue,
      ComparisonOperators op,
      CFStore thenStore,
      CFStore elseStore,
      boolean isLoopCondition) {

    AnnotationMirror leftAnno;
    AnnotationMirror rightAnno;
    try {
      leftAnno = annotationBeforeRounding(leftNode, getValueAnnotation(leftValue));
      rightAnno = annotationBeforeRounding(rightNode, getValueAnnotation(rightValue));
    } catch (Exception e) {
      // Because of crash when using `-Acfgviz=...,verbose`. TODO: fix.
      return null;
    }

    if (atypeFactory.isIntRange(leftAnno)
        || atypeFactory.isIntRange(rightAnno)
        || (isLoopCondition
            && (AnnotationUtils.areSameByName(leftAnno, ValueAnnotatedTypeFactory.INTVAL_NAME)
                || AnnotationUtils.areSameByName(rightAnno, ValueAnnotatedTypeFactory.INTVAL_NAME)))
        || isIntegralUnknownVal(rightNode, rightAnno)
        || isIntegralUnknownVal(leftNode, leftAnno)) {
      // If either is @UnknownVal, then refineIntRanges will treat it as the max range and
      // thus refine it if possible.
      // If one is a range and the other is an @IntVal, then `refineIntRanges` will convert the
      // @IntVal to a range.  This is less precise in some cases, but avoids the complexity of
      // comparing a list of values to a range. (This could be implemented in the future.)
      return refineIntRanges(
          leftNode, leftAnno, rightNode, rightAnno, op, thenStore, elseStore, isLoopCondition);
    }

    // `lefts` and `rights` are the possible values of the operands, as values of each operand's
    // own type (such as `int`), not of the type that the comparison widens it to (such as
    // `float`).  The comparison compares the widened values, but widening can round a value, as
    // `(float) 16777217` is 16777216f.  Refining an operand by its widened values could
    // therefore store a value that the operand never has.
    // The annotation of a `float` operand might have a value that no `float` has, which converting
    // to `float` can round to either of two `float`s; `roundToFloat` keeps both.  See
    // `ValueAnnotatedTypeFactory.roundToFloat`.
    TypeMirror leftType = numericType(JavaExpression.fromNode(leftNode).getType());
    TypeMirror rightType = numericType(JavaExpression.fromNode(rightNode).getType());
    List<? extends Number> lefts =
        getNumericalValues(leftType, atypeFactory.roundToFloat(leftAnno, leftType));
    List<? extends Number> rights =
        getNumericalValues(rightType, atypeFactory.roundToFloat(rightAnno, rightType));

    if (lefts == null || rights == null) {
      // Appropriately handle bottom when something is compared to bottom.
      if (AnnotationUtils.areSame(leftAnno, atypeFactory.BOTTOMVAL)
          || AnnotationUtils.areSame(rightAnno, atypeFactory.BOTTOMVAL)) {
        return Collections.emptyList();
      }
      return null;
    }

    // This is a list of all the values that the expression can evaluate to.
    int numResultValues = lefts.size() * rights.size();
    List<Boolean> resultValues = new ArrayList<>(numResultValues);

    // The values with which to refine each operand; the elements correspond to those of `lefts` and
    // `rights`.
    List<? extends Number> storedLefts = valuesAsWritten(leftType, leftAnno, lefts);
    List<? extends Number> storedRights = valuesAsWritten(rightType, rightAnno, rights);

    // These lists are used to refine the values in the store based on the results of the
    // comparison.
    List<Number> thenLeftVals = new ArrayList<>(numResultValues);
    List<Number> elseLeftVals = new ArrayList<>(numResultValues);
    List<Number> thenRightVals = new ArrayList<>(numResultValues);
    List<Number> elseRightVals = new ArrayList<>(numResultValues);

    List<? extends Number> widenedLefts =
        NumberUtils.castNumbers(numericType(leftNode.getType()), lefts);
    List<? extends Number> widenedRights =
        NumberUtils.castNumbers(numericType(rightNode.getType()), rights);
    for (int leftIndex = 0; leftIndex < lefts.size(); leftIndex++) {
      NumberMath nmLeft = NumberMath.getNumberMath(widenedLefts.get(leftIndex));
      for (int rightIndex = 0; rightIndex < rights.size(); rightIndex++) {
        Number right = widenedRights.get(rightIndex);
        Boolean result =
            switch (op) {
              case EQUAL -> nmLeft.equalTo(right);
              case GREATER_THAN -> nmLeft.greaterThan(right);
              case GREATER_THAN_EQ -> nmLeft.greaterThanEq(right);
              case LESS_THAN -> nmLeft.lessThan(right);
              case LESS_THAN_EQ -> nmLeft.lessThanEq(right);
              case NOT_EQUAL -> nmLeft.notEqualTo(right);
              default -> throw new TypeSystemError("ValueTransfer: unsupported operation: " + op);
            };
        resultValues.add(result);
        if (result) {
          thenLeftVals.add(storedLefts.get(leftIndex));
          thenRightVals.add(storedRights.get(rightIndex));
        } else {
          elseLeftVals.add(storedLefts.get(leftIndex));
          elseRightVals.add(storedRights.get(rightIndex));
        }
      }
    }

    createAnnotationFromResultsAndAddToStore(thenStore, thenLeftVals, leftNode);
    createAnnotationFromResultsAndAddToStore(elseStore, elseLeftVals, leftNode);
    createAnnotationFromResultsAndAddToStore(thenStore, thenRightVals, rightNode);
    createAnnotationFromResultsAndAddToStore(elseStore, elseRightVals, rightNode);

    return resultValues;
  }

  /**
   * Returns the annotation of a comparison operand, before any implicit conversion from an integral
   * type to a floating-point type. The annotation of the conversion contains rounded values (see
   * {@link ValueAnnotatedTypeFactory#getWidenedAnnotations}), but the comparison refines the
   * operand of the conversion, which might not have those values. For example, if {@code i} is
   * {@code @IntVal(16777217)}, then in {@code i == f}, the annotation of the conversion of {@code
   * i} to {@code float} is {@code @IntVal(16777216)}, and this method returns
   * {@code @IntVal(16777217)}.
   *
   * @param node a comparison operand
   * @param anno the annotation of {@code node}
   * @return the annotation of the operand of {@code node}, if {@code node} is a widening conversion
   *     from an integral type to a floating-point type; otherwise {@code anno}
   */
  private AnnotationMirror annotationBeforeRounding(Node node, AnnotationMirror anno) {
    if (!(node instanceof WideningConversionNode widening)
        || !TypesUtils.isFloatingPoint(node.getType())) {
      return anno;
    }
    Node operand = widening.getOperand();
    TypeKind operandKind = TypeKindUtils.primitiveOrBoxedToTypeKind(operand.getType());
    if (operandKind == null || !TypeKindUtils.isIntegral(operandKind)) {
      return anno;
    }
    AnnotationMirror operandAnno = storedAnnotation(operand);
    return operandAnno == null
        ? anno
        : atypeFactory.convertSpecialIntRangeToStandardIntRange(operandAnno, operandKind);
  }

  /**
   * Returns the values with which to refine an expression after a comparison. If {@code type} is
   * integral and {@code anno} is an {@code @IntVal} annotation, those are the values that {@code
   * anno} contains. Otherwise, they are {@code castValues}.
   *
   * <p>An {@code @IntVal} annotation can write a negative value as the unsigned number with the
   * same bits. For example, a {@code byte} that is {@code @IntVal(200)} has the run-time value -56.
   * A comparison uses the run-time value, but the greatest lower bound of {@code @IntVal(-56)} and
   * the stored annotation {@code @IntVal(200)} is bottom, so refinement must use 200.
   *
   * @param type the type of an expression
   * @param anno the Value Checker annotation of the expression
   * @param castValues the values of {@code anno}, cast to {@code type}
   * @return the values with which to refine the expression; each element corresponds to the element
   *     of {@code castValues} at the same index
   */
  private List<? extends Number> valuesAsWritten(
      TypeMirror type, AnnotationMirror anno, List<? extends Number> castValues) {
    return TypesUtils.isIntegralPrimitiveOrBoxed(type)
            && AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.INTVAL_NAME)
        ? atypeFactory.getIntValues(anno)
        : castValues;
  }

  /**
   * Returns a numeric type for a comparison operand of the given type. That is the type itself if
   * it is a primitive or boxed numeric type, and otherwise, for a type variable or intersection
   * type, the first of its bounds that is one, as {@code Integer} for a type variable {@code T
   * extends Integer}. A switch selector whose type is such a type variable keeps that type when the
   * switch has a {@code case null} label, so the comparison of the selector with a constant has an
   * operand of that type.
   *
   * @param type the type of a comparison operand
   * @return a primitive or boxed numeric type for {@code type}, or {@code type} itself if there is
   *     none
   */
  private static TypeMirror numericType(TypeMirror type) {
    if (TypeKindUtils.primitiveOrBoxedToTypeKind(type) != null) {
      return type;
    }
    if (type.getKind() == TypeKind.TYPEVAR) {
      TypeMirror upperBound = ((TypeVariable) type).getUpperBound();
      TypeMirror result = numericType(upperBound);
      return TypeKindUtils.primitiveOrBoxedToTypeKind(result) != null ? result : type;
    }
    if (type.getKind() == TypeKind.INTERSECTION) {
      for (TypeMirror bound : ((IntersectionType) type).getBounds()) {
        TypeMirror result = numericType(bound);
        if (TypeKindUtils.primitiveOrBoxedToTypeKind(result) != null) {
          return result;
        }
      }
    }
    return type;
  }

  /**
   * Calculates the result of a binary comparison on a pair of intRange annotations, and refines
   * annotations appropriately.
   */
  private @Nullable List<Boolean> refineIntRanges(
      Node leftNode,
      AnnotationMirror leftAnno,
      Node rightNode,
      AnnotationMirror rightAnno,
      ComparisonOperators op,
      CFStore thenStore,
      CFStore elseStore,
      boolean isLoopCondition) {

    // Convert @IntVal into a range.
    Range leftRange = getIntRangeFromAnnotation(leftNode, leftAnno);
    Range rightRange = getIntRangeFromAnnotation(rightNode, rightAnno);
    // The range of a floating-point operand encloses its values, which is what == and != and the
    // strict comparisons need.  A non-strict comparison of an integral operand against it uses a
    // tighter bound: for an int i, i <= 5.5 implies i <= 5, and i >= 5.5 implies i >= 6.
    Range rightUpperForLeft = integralBound(rightRange, rightAnno, leftNode, true);
    Range rightLowerForLeft = integralBound(rightRange, rightAnno, leftNode, false);
    Range leftUpperForRight = integralBound(leftRange, leftAnno, rightNode, true);
    Range leftLowerForRight = integralBound(leftRange, leftAnno, rightNode, false);

    // Rounding an integer to a floating-point type might change it, but it cannot change the
    // outcome of a comparison against a small enough value, such as `i < 100f`.  See
    // `exactBound`.
    if (mightExceedLongRange(leftNode, leftRange)
        || mightExceedLongRange(rightNode, rightRange)
        || (mightWidenInexactly(leftNode, leftAnno, leftRange)
            && !isBelowExactBound(rightRange, leftNode))
        || (mightWidenInexactly(rightNode, rightAnno, rightRange)
            && !isBelowExactBound(leftRange, rightNode))) {
      // Refining would be unsound.  For example, `l < Double.POSITIVE_INFINITY` is true even if `l`
      // is Long.MAX_VALUE, and `i == 16777216f` is true even if `i` is 16777217.
      return null;
    }

    // Special case for loop conditions:  If inequality against a constant, then widen to the entire
    // range permitted by the constant.  The fixed-point loop is likely to get to that value
    // eventually, and this is both more efficient and more precise than leaving it to the usual
    // widening operation.

    // TODO: This does not handle comparisons when the lhs is the integer literal, as in "0 < i" or
    // "10 > i".  I think that those are quite rare, but if they are important, support them.
    JavaExpression leftJe = JavaExpression.fromNode(leftNode);
    boolean rightIsLoopBoundLiteral =
        isLoopCondition
            && rightNode instanceof IntegerLiteralNode
            && CFAbstractStore.canInsertJavaExpression(leftJe);

    final Range thenLeftRange;
    final Range thenRightRange;
    final Range elseLeftRange;
    final Range elseRightRange;

    switch (op) {
      case EQUAL -> {
        thenLeftRange = leftRange.refineEqualTo(rightRange);
        thenRightRange = thenLeftRange; // Equality only needs to be computed once.
        elseLeftRange = leftRange.refineNotEqualTo(rightRange);
        elseRightRange = rightRange.refineNotEqualTo(leftRange);
      }
      case GREATER_THAN -> {
        if (rightIsLoopBoundLiteral) {
          thenLeftRange = Range.createOrNothing(rightRange.from + 1, leftRange.to);
          thenRightRange = rightRange;
        } else {
          thenLeftRange = leftRange.refineGreaterThan(rightRange);
          thenRightRange = rightRange.refineLessThan(leftRange);
        }
        elseLeftRange = leftRange.refineLessThanEq(rightUpperForLeft);
        elseRightRange = rightRange.refineGreaterThanEq(leftLowerForRight);
      }
      case GREATER_THAN_EQ -> {
        if (rightIsLoopBoundLiteral) {
          thenLeftRange = Range.createOrNothing(rightRange.from, leftRange.to);
          thenRightRange = rightRange;
        } else {
          thenLeftRange = leftRange.refineGreaterThanEq(rightLowerForLeft);
          thenRightRange = rightRange.refineLessThanEq(leftUpperForRight);
        }
        elseLeftRange = leftRange.refineLessThan(rightRange);
        elseRightRange = rightRange.refineGreaterThan(leftRange);
      }
      case LESS_THAN -> {
        if (rightIsLoopBoundLiteral) {
          thenLeftRange = Range.createOrNothing(leftRange.from, rightRange.to - 1);
          thenRightRange = rightRange;
        } else {
          thenLeftRange = leftRange.refineLessThan(rightRange);
          thenRightRange = rightRange.refineGreaterThan(leftRange);
        }
        elseLeftRange = leftRange.refineGreaterThanEq(rightLowerForLeft);
        elseRightRange = rightRange.refineLessThanEq(leftUpperForRight);
      }
      case LESS_THAN_EQ -> {
        if (rightIsLoopBoundLiteral) {
          thenLeftRange = Range.createOrNothing(leftRange.from, rightRange.to);
          thenRightRange = rightRange;
        } else {
          thenLeftRange = leftRange.refineLessThanEq(rightUpperForLeft);
          thenRightRange = rightRange.refineGreaterThanEq(leftLowerForRight);
        }
        elseLeftRange = leftRange.refineGreaterThan(rightRange);
        elseRightRange = rightRange.refineLessThan(leftRange);
      }
      case NOT_EQUAL -> {
        thenLeftRange = leftRange.refineNotEqualTo(rightRange);
        thenRightRange = rightRange.refineNotEqualTo(leftRange);
        elseLeftRange = leftRange.refineEqualTo(rightRange);
        elseRightRange = elseLeftRange; // Equality only needs to be computed once.
      }
      default -> throw new TypeSystemError("ValueTransfer: unsupported operation: " + op);
    }

    if (rightIsLoopBoundLiteral) {
      // Replace current annotation in store, don't LUB.
      AnnotationMirror thenLeftAnno = atypeFactory.createIntRangeAnnotation(thenLeftRange);
      thenStore.replaceValue(leftJe, thenLeftAnno);
    } else {
      createAnnotationFromRangeAndAddToStore(thenStore, thenLeftRange, leftNode, leftAnno);
    }
    createAnnotationFromRangeAndAddToStore(thenStore, thenRightRange, rightNode, rightAnno);
    createAnnotationFromRangeAndAddToStore(elseStore, elseLeftRange, leftNode, leftAnno);
    createAnnotationFromRangeAndAddToStore(elseStore, elseRightRange, rightNode, rightAnno);

    // TODO: Refine the type of the comparison.
    return null;
  }

  /**
   * Returns true if every value in {@code range} has a magnitude less than {@link #exactBound(Node)
   * exactBound(node)}. If so, the conversions in {@code node} cannot change the outcome of
   * comparing {@code node} to a value in {@code range}, even if they round the value of {@code
   * node}.
   *
   * @param range a range
   * @param node a node whose value is compared to a value in {@code range}
   * @return true if every value in {@code range} has a magnitude less than {@code exactBound(node)}
   */
  private static boolean isBelowExactBound(Range range, Node node) {
    long bound = exactBound(node);
    return bound > 0 && range.isWithin(1 - bound, bound - 1);
  }

  /**
   * Returns a bound below which the conversions in {@code node} do not change an integer, or 0 if
   * some conversion in {@code node} is not monotonic. Here, {@code node} is an implicit widening or
   * narrowing conversion or an explicit cast, possibly of another conversion, or any other node,
   * which this method treats as a chain of no conversions. An assignment in the chain is looked
   * through to its right-hand side, as in {@code d = (f = i)}, in which the conversion of {@code i}
   * to {@code float} might round it. The bound is 2<sup>24</sup> if {@code node} or an expression
   * in the chain has type {@code float}, as in {@code (double) (float) i}; otherwise 2<sup>53</sup>
   * if one has type {@code double}; otherwise {@link Integer#MAX_VALUE} if one has type {@code
   * int}; and otherwise {@link Long#MAX_VALUE}. A conversion from a floating-point type to {@code
   * int} or {@code long} maps a value that is too large to {@link Integer#MAX_VALUE} or {@link
   * Long#MAX_VALUE}, so those are the bounds rather than 2<sup>31</sup> and 2<sup>63</sup>.
   *
   * <p>A widening conversion and a conversion from a floating-point type to {@code int} or {@code
   * long} are monotonic, but a narrowing conversion to {@code byte}, {@code short}, or {@code
   * char}, or from {@code long} to {@code int}, is not. For example, {@code (byte) 127} is 127 but
   * {@code (byte) 128} is -128.
   *
   * <p>If the result B is positive, then the conversions in {@code node} map an integer whose
   * magnitude is less than B to itself, and an integer whose magnitude is at least B to a value
   * whose magnitude is at least B and whose sign is the same. Therefore, comparing the converted
   * value to a value c whose magnitude is less than B has the same outcome as comparing the
   * unconverted value to c. The innermost expression of the chain counts as a conversion if its
   * type is floating-point, because its value might have been rounded by an earlier conversion, as
   * in {@code float f = i;}.
   *
   * @param node a node
   * @return a bound below which the conversions in {@code node} do not change an integer, or 0 if
   *     some conversion in {@code node} is not monotonic
   */
  private static long exactBound(Node node) {
    long bound = Long.MAX_VALUE;
    while (true) {
      if (node instanceof AssignmentNode assignment) {
        // The value of an assignment is that of its right-hand side, which might contain a
        // conversion, as in `d = (f = i)`.
        node = assignment.getExpression();
        continue;
      }
      TypeKind toKind = TypeKindUtils.primitiveOrBoxedToTypeKind(node.getType());
      if (toKind == TypeKind.FLOAT) {
        bound = Math.min(bound, 1L << 24);
      } else if (toKind == TypeKind.DOUBLE) {
        bound = Math.min(bound, 1L << 53);
      } else if (toKind == TypeKind.INT) {
        // A conversion from a floating-point type to int maps a large value, such as 2^31, to
        // Integer.MAX_VALUE, whose magnitude is less than 2^31.  So the bound is Integer.MAX_VALUE.
        bound = Math.min(bound, Integer.MAX_VALUE);
      }
      Node operand;
      if (node instanceof WideningConversionNode widening) {
        operand = widening.getOperand();
      } else if (node instanceof TypeCastNode cast) {
        operand = cast.getOperand();
      } else if (node instanceof NarrowingConversionNode narrowing) {
        operand = narrowing.getOperand();
      } else {
        return bound;
      }
      TypeKind fromKind = TypeKindUtils.primitiveOrBoxedToTypeKind(operand.getType());
      if (fromKind == null
          || toKind == null
          || !TypeKindUtils.isNumericPrimitive(fromKind)
          || !TypeKindUtils.isNumericPrimitive(toKind)) {
        return 0;
      }
      if (TypeKindUtils.isIntegral(toKind)
          && TypeKindUtils.getPrimitiveConversionKind(fromKind, toKind)
              == TypeKindUtils.PrimitiveConversionKind.NARROWING
          && !(TypeKindUtils.isFloatingPoint(fromKind)
              && (toKind == TypeKind.INT || toKind == TypeKind.LONG))) {
        return 0;
      }
      node = operand;
    }
  }

  /**
   * Returns true if {@code node} has a floating-point type and {@code range} contains {@link
   * Long#MIN_VALUE} or {@link Long#MAX_VALUE}. Such a node might have a value that no range of
   * integers contains, such as an infinity or 1e19, because {@link #getIntRangeFromAnnotation(Node,
   * AnnotationMirror)} represents a value that lies beyond a bound of {@code long} by that bound.
   *
   * @param node a node
   * @param range the range of {@code node}'s value
   * @return true if {@code node} has a floating-point type and {@code range} contains {@link
   *     Long#MIN_VALUE} or {@link Long#MAX_VALUE}
   */
  private static boolean mightExceedLongRange(Node node, Range range) {
    return (range.contains(Long.MIN_VALUE) || range.contains(Long.MAX_VALUE))
        && TypesUtils.isFloatingPoint(JavaExpression.fromNode(node).getType());
  }

  /**
   * Returns true if {@code node} is a conversion (an implicit widening conversion or an explicit
   * cast, possibly of another conversion) that converts a value to a floating-point type, and the
   * conversion might round a value in {@code range}. For example, {@code (float) 16777217} is
   * 16777216f. This method checks every conversion in a chain such as {@code (double) (float) i},
   * in which the cast to {@code float} might round {@code i}. An assignment in the chain is looked
   * through to its right-hand side, as in {@code d = (f = i)}, in which the conversion of {@code i}
   * to {@code float} might round it.
   *
   * <p>This method checks each conversion against the range that the analysis has computed for the
   * conversion's operand. For example, it checks the cast to {@code float} in {@code (double)
   * (byte) (float) i} against the range of {@code i}.
   *
   * <p>This method also returns true if the innermost expression of the chain (or {@code node}
   * itself, if it is not a conversion) has a floating-point type and its range contains an integer
   * that the type cannot represent exactly. Such a range might describe integers from before a
   * conversion rounded them, as the annotation of {@code b ? i : 2.5f} can. A conversion rounds the
   * annotation, but this check is conservative: it does not distinguish a range whose bounds were
   * rounded from one whose bounds were not. The check uses the precision of the type of the
   * expression: a conversion of a {@code float} to {@code double}, as in {@code double d = (float)
   * i;}, rounds the annotation of the {@code float}, so the annotation of a {@code double} is not
   * stale with respect to the precision of {@code float}. The check does not apply to a
   * floating-point literal, whose annotation describes its run-time value: {@code (double)
   * 20_000_000f} does not round. Nor does it apply to a {@link
   * org.checkerframework.common.value.qual.DoubleVal} annotation of a {@code double}, nor to one of
   * a {@code float} whose integral values a {@code float} can represent exactly, because such an
   * annotation describes run-time values: if {@code d} is {@code @DoubleVal(16777217.0)}, then
   * {@code d} is 16777217.0.
   *
   * @param node a node
   * @param anno the annotation of {@code node}'s value, or null if it is unknown
   * @param range the range of {@code node}'s value
   * @return true if {@code node} is a conversion to a floating-point type that might round a value
   *     in {@code range}, or a floating-point expression whose range contains an integer that its
   *     type cannot represent exactly
   */
  private boolean mightWidenInexactly(Node node, @Nullable AnnotationMirror anno, Range range) {
    if (range.isNothing()) {
      return false;
    }
    while (true) {
      if (node instanceof AssignmentNode assignment) {
        // The value of an assignment is that of its right-hand side, which a conversion might have
        // rounded, as `f = i` does in `d = (f = i)`.
        node = assignment.getExpression();
        continue;
      }
      Node operand;
      if (node instanceof WideningConversionNode widening) {
        operand = widening.getOperand();
      } else if (node instanceof TypeCastNode cast) {
        operand = cast.getOperand();
      } else if (node instanceof NarrowingConversionNode narrowing) {
        operand = narrowing.getOperand();
      } else {
        if (node instanceof FloatLiteralNode || node instanceof DoubleLiteralNode) {
          // The annotation of a floating-point literal describes its run-time value, as for
          // `20_000_000f`, so its range contains its value.
          return false;
        }
        // `node` is not a conversion, but its annotation might contain integers from before a
        // conversion rounded them, as for `b ? i : 2.5f`.  If so, its range might not contain its
        // value.  A conversion of a `float` to `double`, as in `double d = (float) i;`, rounds the
        // annotation of the `float` (`getWidenedAnnotations` and a cast do so), so the precision of
        // the type of `node` determines whether its annotation might be stale.
        TypeKind kind = TypeKindUtils.primitiveOrBoxedToTypeKind(node.getType());
        if (kind == null || !TypeKindUtils.isFloatingPoint(kind)) {
          return false;
        }
        if (anno != null
            && AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.DOUBLEVAL_NAME)) {
          // The @DoubleVal annotation of a `double` describes its run-time values, as for
          // `double d = 16777217.0;`:  `getWidenedAnnotations` and a cast round the annotation of
          // a `float` that is converted to `double`.
          if (kind == TypeKind.DOUBLE) {
            return false;
          }
          // A @DoubleVal annotation of a `float` is stale only if it contains an integer that a
          // `float` cannot represent exactly, as the least upper bound for `b ? i : 2.5f` might.
          // Otherwise, its values are run-time values, as for `float f = 20_000_000f;`.
          for (Double value : atypeFactory.getDoubleValues(anno)) {
            double v = value;
            if (v == Math.rint(v) && (double) (float) v != v) {
              return true;
            }
          }
          return false;
        }
        if (anno != null
            && AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.INTVAL_NAME)) {
          // An @IntVal annotation is stale only if it contains an integer that the type of `node`
          // cannot represent exactly, as `@IntVal(16777217) float` does.  Otherwise, its
          // values are run-time values, as for `float f = i;` where `i` is 20_000_000, or for
          // `double d = i;` where `i` is 16777217.
          for (Long value : atypeFactory.getIntValues(anno)) {
            if (!isExactlyRepresentable(value, kind)) {
              return true;
            }
          }
          return false;
        }
        return mightConvertInexactly(TypeKind.LONG, kind, range);
      }
      TypeKind fromKind = TypeKindUtils.primitiveOrBoxedToTypeKind(operand.getType());
      TypeKind toKind = TypeKindUtils.primitiveOrBoxedToTypeKind(node.getType());
      AnnotationMirror operandAnno = storedAnnotation(operand);
      Range operandRange =
          operandAnno == null ? Range.EVERYTHING : getIntRangeFromAnnotation(operand, operandAnno);
      if (fromKind != null
          && toKind != null
          && mightConvertInexactly(fromKind, toKind, operandRange)) {
        return true;
      }
      anno = operandAnno;
      range = operandRange;
      node = operand;
    }
  }

  /**
   * Returns the Value Checker annotation of the value of {@code node} that the analysis has
   * computed, or null if the analysis has not computed one or if the type of {@code node} is
   * neither a numeric primitive type nor its boxed type.
   *
   * @param node a node
   * @return the Value Checker annotation of the value of {@code node} that the analysis has
   *     computed, or null if the analysis has not computed one or if the type of {@code node} is
   *     neither a numeric primitive type nor its boxed type
   */
  private @Nullable AnnotationMirror storedAnnotation(Node node) {
    TypeKind kind = TypeKindUtils.primitiveOrBoxedToTypeKind(node.getType());
    if (kind == null || !TypeKindUtils.isNumericPrimitive(kind)) {
      // For example, the type of `list.get(0)` might be `capture of ? extends Integer`.
      return null;
    }
    CFValue value = analysis.getValue(node);
    if (value == null) {
      return null;
    }
    return getValueAnnotation(value);
  }

  /**
   * Returns true if the given floating-point type can represent the given integer exactly. That is
   * the case if the integer, divided by its greatest power-of-two factor, has a magnitude of at
   * most the number of bits in the significand of the type, including the implicit leading bit: 24
   * for {@code float} and 53 for {@code double}.
   *
   * @param value an integer
   * @param kind {@link TypeKind#FLOAT} or {@link TypeKind#DOUBLE}
   * @return true if converting {@code value} to the type {@code kind} does not round it
   */
  private static boolean isExactlyRepresentable(long value, TypeKind kind) {
    if (value == 0) {
      return true;
    }
    // For Long.MIN_VALUE, which is -2^63, the quotient is 1.
    long oddPart = value / Long.lowestOneBit(value);
    return Math.abs(oddPart) < (1L << (kind == TypeKind.FLOAT ? 24 : 53));
  }

  /**
   * Returns true if converting a value in {@code range} from type {@code fromKind} to the
   * floating-point type {@code toKind} might round it.
   *
   * <p>A value of an integral type other than {@code long} lies within the bounds of {@code int},
   * even if {@code range} is wider, as it is for an unannotated {@code int}, whose range is that of
   * {@code long}. So this method considers only the part of {@code range} within those bounds. For
   * example, it returns false for every range when converting from {@code int} to {@code double}.
   *
   * @param fromKind the kind of the type of the value before the conversion
   * @param toKind the kind of the type of the value after the conversion
   * @param range a range that contains the value
   * @return true if {@code toKind} is a floating-point type and converting a value in {@code range}
   *     from {@code fromKind} to {@code toKind} might round it
   */
  private static boolean mightConvertInexactly(TypeKind fromKind, TypeKind toKind, Range range) {
    // The limit is the magnitude beyond which some integers are not representable:  2 to the power
    // of the number of bits in the significand, including the implicit leading bit.
    long limit;
    if (toKind == TypeKind.FLOAT && fromKind != TypeKind.FLOAT) {
      // A conversion from an integral type or from double to float might round an integer.
      limit = 1L << 24;
    } else if (toKind == TypeKind.DOUBLE && TypeKindUtils.isIntegral(fromKind)) {
      limit = 1L << 53;
    } else {
      return false;
    }
    long from = range.from;
    long to = range.to;
    if (TypeKindUtils.isIntegral(fromKind) && fromKind != TypeKind.LONG) {
      // A byte, short, char, or int value lies within the bounds of int.
      from = Math.max(from, Integer.MIN_VALUE);
      to = Math.min(to, Integer.MAX_VALUE);
    }
    return from <= to && (from < -limit || to > limit);
  }

  /**
   * Takes a list of result values (i.e., the values possible after the comparison) and creates the
   * appropriate annotation from them, then combines that annotation with the existing annotation on
   * the node. The resulting annotation is inserted into the store.
   *
   * @param store the store
   * @param results the result values, of the type of the expression that {@code node} represents
   *     (which is the type before any widening conversion), except that a negative value can be
   *     written as the unsigned number with the same bits, such as 200 for the {@code byte} -56
   * @param node the node whose existing annotation to refine
   */
  private void createAnnotationFromResultsAndAddToStore(CFStore store, List<?> results, Node node) {
    AnnotationMirror anno =
        atypeFactory.createResultingAnnotation(JavaExpression.fromNode(node).getType(), results);
    addAnnotationToStore(store, anno, node);
  }

  /**
   * Takes a range and creates the appropriate annotation from it, then combines that annotation
   * with the existing annotation on the node. The resulting annotation is inserted into the store.
   *
   * <p>Does nothing if the node's value has a floating-point type and {@code nodeAnno} is not
   * {@code @IntRange} or {@code @IntVal}, because a range of integers does not contain a
   * floating-point value that lies between two integers, such as 99.5. A floating-point value whose
   * annotation is {@code @IntRange} or {@code @IntVal} is an integer, so it is refined. The operand
   * of a widening conversion, such as an int that is compared to a double, is refined too; {@code
   * refineIntRanges} does not call this method if the conversion might round the operand's value.
   *
   * @param store the store
   * @param range the range to create an annotation for
   * @param node a node whose existing annotation to refine
   * @param nodeAnno the Constant Value Checker annotation of {@code node}'s value before the
   *     refinement
   */
  private void createAnnotationFromRangeAndAddToStore(
      CFStore store, Range range, Node node, AnnotationMirror nodeAnno) {
    TypeMirror type = JavaExpression.fromNode(node).getType();
    if (TypesUtils.isFloatingPoint(type)
        && !atypeFactory.isIntRange(nodeAnno)
        && !AnnotationUtils.areSameByName(nodeAnno, ValueAnnotatedTypeFactory.INTVAL_NAME)) {
      return;
    }
    AnnotationMirror anno =
        atypeFactory.createIntRangeAnnotation(includeRoundedBounds(range, type));
    addAnnotationToStore(store, anno, node);
  }

  /**
   * Returns {@code range}, widened to include the result of converting each of its values to {@code
   * type}, if {@code type} is floating-point. Otherwise, returns {@code range}.
   *
   * <p>The range of a floating-point expression might contain integers that its type cannot
   * represent, such as [16777217, 16777217] for an expression of type {@code @IntVal(16777217)
   * float}, whose value is 16777216f. Rounding is monotonic, so the rounded values lie between the
   * rounded bounds of the range.
   *
   * @param range a range of integers
   * @param type the type of an expression whose value is in {@code range}, or is the result of
   *     converting a value in {@code range} to {@code type}
   * @return a range that contains both the values in {@code range} and the results of converting
   *     them to {@code type}
   */
  private static Range includeRoundedBounds(Range range, TypeMirror type) {
    if (range.isNothing() || !TypesUtils.isFloatingPoint(type)) {
      return range;
    }
    boolean isFloat = TypeKindUtils.primitiveOrBoxedToTypeKind(type) == TypeKind.FLOAT;
    long roundedFrom = isFloat ? (long) (float) range.from : (long) (double) range.from;
    long roundedTo = isFloat ? (long) (float) range.to : (long) (double) range.to;
    return Range.create(Math.min(range.from, roundedFrom), Math.max(range.to, roundedTo));
  }

  /**
   * Adds an annotation to the store, by computing its GLB with the current value. That is, both the
   * current value and the new one are simultaneously true after this method call.
   *
   * @param store the store to side-effect
   * @param anno the new value for the node
   * @param node the node whose value to update in the store
   */
  private void addAnnotationToStore(CFStore store, AnnotationMirror anno, Node node) {
    // `anno` describes the values of `node` before any widening conversion, of the operand's own
    // type (see `calculateBinaryComparison` and `refineIntRanges`), so it applies to the operand
    // of a widening conversion even if the conversion might round, as from `int` to `float`.
    // nodesWithValueOf omits such an operand, so start from the operand.
    Node unwidened = node;
    while (unwidened instanceof WideningConversionNode widening) {
      unwidened = widening.getOperand();
    }
    // Refine each node that has the value of `node` when the comparison completes.
    for (Node candidate : nodesWithValueOf(unwidened)) {
      // nodesWithValueOf returns a widening conversion only if it does not change the value of its
      // operand, as in `a.length == 5.0`.  JavaExpression.fromNode ignores the conversion, so use
      // its operand, whose type is the type of `je`, for the conversion and the dispatch below.
      Node internal = candidate;
      while (internal instanceof WideningConversionNode widening) {
        internal = widening.getOperand();
      }
      JavaExpression je = JavaExpression.fromNode(internal);
      CFValue currentValueFromStore;
      if (CFAbstractStore.canInsertJavaExpression(je)) {
        currentValueFromStore = store.getValue(je);
      } else {
        // Don't just `continue;` which would skip the calls to refine{Array,String}...
        currentValueFromStore = null;
      }
      AnnotationMirror currentAnno =
          (currentValueFromStore == null
              ? atypeFactory.UNKNOWNVAL
              : getValueAnnotation(currentValueFromStore));
      // Round the stored annotation whatever the kind of `anno`:  an `@IntRange` for the values of
      // a `float` that a comparison permits is also incomparable to the unrounded `@IntVal` of an
      // integer that was converted to the `float`.  `roundToType` returns its argument for a
      // non-floating-point type.
      // True if the stored annotation is a range that is too wide to enumerate and that might
      // contain integers that were not rounded to the type of `je`.
      boolean storedWideRange = false;
      if (TypesUtils.isFloatingPoint(je.getType())) {
        AnnotationMirror roundedAnno = roundToType(currentAnno, je.getType());
        if (!AnnotationUtils.areSame(roundedAnno, currentAnno)) {
          if (AnnotationUtils.areSame(roundedAnno, atypeFactory.UNKNOWNVAL)) {
            // The stored annotation is a range too wide to enumerate.  It remains sound, so
            // `insertValue` may keep it, unless the greatest lower bound below is more precise.
            storedWideRange = true;
          } else {
            // The stored annotation is for unrounded integers, so it might be incomparable to the
            // greatest lower bound below, in which case `insertValue` would keep the stored
            // annotation and discard the greatest lower bound.  The greatest lower bound
            // incorporates `roundedAnno`, so discard the stored annotation.  The Constant Value
            // Checker has a single qualifier hierarchy, so no other qualifier is lost.
            store.clearValue(je);
          }
        }
        currentAnno = roundedAnno;
      }
      // Combine the new annotations based on the results of the comparison with the existing
      // type.  `je` might have a different type than `node`, as when `node` is a widening cast
      // and `je` is its operand.
      AnnotationMirror newAnno =
          qualHierarchy.greatestLowerBoundShallow(
              writtenAs(convertToTypeOf(anno, je), currentAnno, je.getType()),
              je.getType(),
              currentAnno,
              je.getType());
      if (newAnno != null) {
        if (storedWideRange
            && (AnnotationUtils.areSameByName(newAnno, ValueAnnotatedTypeFactory.DOUBLEVAL_NAME)
                || AnnotationUtils.areSameByName(newAnno, ValueAnnotatedTypeFactory.INTVAL_NAME))) {
          // The stored range might be incomparable to `newAnno`, as `@IntRange(from = 268435457,
          // to = 268435468)` is to `@DoubleVal(268435456)` for a `float` that is converted from an
          // `int` in that range and then compared to 268435456d.  Then `insertValue` would keep
          // the stored range.  `newAnno` is a finite set of the values that the comparison
          // permits, so it is more precise; discard the stored range.
          store.clearValue(je);
        }
        store.insertValue(je, newAnno);
      }

      // Dispatch on `internal`, not `node`:  if `node` is an assignment such as `n = a.length`,
      // then `internal` might be its right-hand side.
      if (internal instanceof FieldAccessNode faNode) {
        refineArrayAtLengthAccess(faNode, store);
      } else if (internal instanceof MethodInvocationNode miNode) {
        refineAtLengthInvocation(miNode, store);
      }
    }
  }

  /**
   * Returns {@code anno}, with each value written the way that {@code currentAnno} writes it.
   *
   * <p>An {@code @IntVal} annotation can write a negative value as the unsigned number with the
   * same bits; see {@link #valuesAsWritten}. An expression and its cast might be written
   * differently. For example, if {@code b} is a {@code byte} that is {@code @IntVal(-56)}, then
   * {@code (@Unsigned byte) b} is {@code @IntVal(200)}. The two annotations represent the same
   * value, but their greatest lower bound is bottom.
   *
   * @param anno a value annotation for an expression of type {@code type}
   * @param currentAnno the current value annotation of the expression
   * @param type the type of the expression
   * @return an annotation that represents the values of {@code anno} that {@code currentAnno}
   *     permits, written as in {@code currentAnno}; or {@code anno} itself if either annotation is
   *     neither {@code @IntVal} nor {@code @IntRange}, or if {@code type} has no alternate way to
   *     write a value
   */
  private AnnotationMirror writtenAs(
      AnnotationMirror anno, AnnotationMirror currentAnno, TypeMirror type) {
    TypeKind kind = TypeKindUtils.primitiveOrBoxedToTypeKind(type);
    if (kind != TypeKind.BYTE && kind != TypeKind.SHORT && kind != TypeKind.INT) {
      // A `char` is never negative, and a `long` annotation element cannot hold the unsigned number
      // for a negative `long`.
      return anno;
    }
    boolean isIntVal = AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.INTVAL_NAME);
    boolean currentIsIntVal =
        AnnotationUtils.areSameByName(currentAnno, ValueAnnotatedTypeFactory.INTVAL_NAME);
    if (!(isIntVal || atypeFactory.isIntRange(anno))
        || !(currentIsIntVal || atypeFactory.isIntRange(currentAnno))) {
      return anno;
    }
    // The number of values of the type, which is the difference between the two ways to write a
    // negative value.
    long modulus = TypeKindUtils.maxValue(kind) - TypeKindUtils.minValue(kind) + 1;

    if (isIntVal) {
      LongPredicate isPermitted = containsPredicate(currentAnno, currentIsIntVal);
      List<Long> result = new ArrayList<>();
      for (long value : atypeFactory.getIntValues(anno)) {
        if (isPermitted.test(value)) {
          result.add(value);
        } else if (isPermitted.test(value - modulus)) {
          result.add(value - modulus);
        } else if (isPermitted.test(value + modulus)) {
          result.add(value + modulus);
        }
      }
      return atypeFactory.createIntValAnnotation(result);
    }

    if (currentIsIntVal) {
      LongPredicate isInAnno = containsPredicate(anno, false);
      List<Long> result = new ArrayList<>();
      for (long value : atypeFactory.getIntValues(currentAnno)) {
        if (isInAnno.test(value)
            || isInAnno.test(value - modulus)
            || isInAnno.test(value + modulus)) {
          result.add(value);
        }
      }
      return atypeFactory.createIntValAnnotation(result);
    }

    Range range = atypeFactory.getRange(anno);
    Range currentRange = atypeFactory.getRange(currentAnno);
    if (range == null
        || currentRange == null
        || range.isNothing()
        || currentRange.isNothing()
        || !currentRange.isWithin(-modulus, modulus)) {
      // The last test prevents overflow in the arithmetic below.
      return anno;
    }
    Range rewritten = Range.NOTHING;
    for (long shift : new long[] {-modulus, modulus}) {
      // The values of `anno` that `currentAnno` permits when they are written differently.
      Range shifted =
          Range.create(currentRange.from + shift, currentRange.to + shift).intersect(range);
      if (!shifted.isNothing()) {
        rewritten = rewritten.union(Range.create(shifted.from - shift, shifted.to - shift));
      }
    }
    return rewritten.isNothing()
        ? anno
        : atypeFactory.createIntRangeAnnotation(rewritten.union(range.intersect(currentRange)));
  }

  /**
   * Returns a predicate that tests whether the given annotation contains a value.
   *
   * @param anno an {@code @IntVal} or {@code @IntRange} annotation
   * @param isIntVal true if {@code anno} is an {@code @IntVal} annotation
   * @return a predicate that tests whether {@code anno} contains a value
   */
  private LongPredicate containsPredicate(AnnotationMirror anno, boolean isIntVal) {
    if (isIntVal) {
      List<Long> values = atypeFactory.getIntValues(anno);
      return values::contains;
    }
    Range range = atypeFactory.getRange(anno);
    if (range == null) {
      throw new BugInCF("Expected @IntVal or @IntRange, got %s", anno);
    }
    return range::contains;
  }

  /**
   * Converts a value annotation for a node, such as a widening cast, to an annotation for an
   * expression that has the same value but a different numeric type, such as the operand of the
   * cast. For example, a {@code @DoubleVal} annotation for {@code (double) i} is converted to an
   * {@code @IntVal} annotation for {@code i}. For an integral {@code internal}, the result contains
   * only the values that are exactly representable in its type; it is bottom if there are none.
   * Non-integral values are never truncated. For a {@code float} {@code internal}, the result
   * contains each value rounded to {@code float}.
   *
   * @param anno a value annotation for a node that has the same value as {@code internal}
   * @param internal the expression to which the result applies
   * @return an annotation for {@code internal} that represents the values of {@code anno} that
   *     {@code internal} can have
   */
  private AnnotationMirror convertToTypeOf(AnnotationMirror anno, JavaExpression internal) {
    if (!AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.DOUBLEVAL_NAME)) {
      // Only a @DoubleVal annotation needs conversion.  No value-preserving conversion goes from a
      // floating-point type to an integral type, so if `internal` is floating-point, then so is
      // the node that `anno` is for.
      return anno;
    }
    TypeKind kind = TypeKindUtils.primitiveOrBoxedToTypeKind(internal.getType());
    if (kind == null) {
      return anno;
    }
    List<Double> doubles = atypeFactory.getDoubleValues(anno);
    switch (kind) {
      case FLOAT -> {
        // Round each value rather than discarding the values that no `float` has.  `anno` might
        // describe a value from before an earlier conversion rounded it to `float`:  if `i` is
        // `@IntVal(16777217)`, then after `float f = i;`, the annotation of `(d = f)` in `(d = f) >
        // 0d` is `@DoubleVal(16777217)`, but `f` is 16777216f.  Discarding 16777217 would make the
        // annotation of `f` bottom in a reachable branch.
        List<Double> floats = new ArrayList<>(doubles.size());
        for (Double d : doubles) {
          double dv = d;
          floats.add(Double.isNaN(dv) ? d : (double) (float) dv);
        }
        return atypeFactory.createDoubleValAnnotation(floats);
      }
      case BYTE, SHORT, CHAR, INT, LONG -> {
        long min = TypeKindUtils.minValue(kind);
        long max = TypeKindUtils.maxValue(kind);
        List<Long> longs = new ArrayList<>(doubles.size());
        for (Double d : doubles) {
          double dv = d;
          // -0x1p63 is Long.MIN_VALUE, and 0x1p63 is one more than Long.MAX_VALUE.
          if (dv == Math.rint(dv) && dv >= -0x1p63 && dv < 0x1p63) {
            long l = (long) dv;
            if (min <= l && l <= max) {
              longs.add(l);
            }
          }
        }
        return atypeFactory.createIntValAnnotation(longs);
      }
      default -> {
        return anno;
      }
    }
  }

  /**
   * Returns an annotation for the run-time values of an expression of type {@code type} whose
   * annotation in the store is {@code anno}.
   *
   * <p>The store might give a floating-point expression an {@code @IntVal} or {@code @IntRange}
   * annotation that contains an integer that its type cannot represent. For example, if a formal
   * parameter {@code f} is declared as {@code @IntVal(16777217) float}, the store gives {@code f}
   * that annotation, but the {@code float} nearest to 16777217 is 16777216f. The greatest lower
   * bound of that annotation and a {@code @DoubleVal} annotation for the values of {@code f} that a
   * comparison permits, such as {@code @DoubleVal(16777216)}, would be bottom, even though the
   * comparison is true. So, if {@code type} is floating-point, this method returns a
   * {@code @DoubleVal} annotation for the values of {@code anno} converted to {@code type}, as the
   * comparison converts them. It returns {@code anno} itself if the conversion does not round any
   * of its values, and {@code @UnknownVal} for a range of integers that is too wide to enumerate.
   *
   * <p>Likewise, the store might give a {@code float} expression a {@code @DoubleVal} annotation
   * with a value that no {@code float} has, as for {@code b ? i : 33554432f} where {@code i} is
   * {@code @IntVal(16777217)}. If {@code type} is {@code float}, this method rounds each value of a
   * {@code @DoubleVal} annotation to {@code float}. It returns {@code anno} itself for any other
   * annotation.
   *
   * @param anno the annotation of an expression of type {@code type}
   * @param type the type of the expression
   * @return an annotation for the values of {@code anno} converted to {@code type}, if {@code type}
   *     is floating-point, {@code anno} is an annotation for integers or {@code @DoubleVal}, and
   *     the conversion might round them; otherwise {@code anno}
   */
  private AnnotationMirror roundToType(AnnotationMirror anno, TypeMirror type) {
    if (!TypesUtils.isFloatingPoint(type)) {
      return anno;
    }
    if (AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.DOUBLEVAL_NAME)) {
      return atypeFactory.roundToFloat(anno, type);
    }
    AnnotationMirror intValAnno =
        atypeFactory.isIntRange(anno) ? atypeFactory.convertIntRangeToIntVal(anno) : anno;
    if (!AnnotationUtils.areSameByName(intValAnno, ValueAnnotatedTypeFactory.INTVAL_NAME)) {
      // `intValAnno` is not an annotation for integers, or it is `@UnknownVal` for a wide range.
      return atypeFactory.isIntRange(anno) ? atypeFactory.UNKNOWNVAL : anno;
    }
    List<Long> intValues = atypeFactory.getIntValues(intValAnno);
    List<? extends Number> roundedValues = NumberUtils.castNumbers(type, intValues);
    if (allConvertExactly(intValues, roundedValues)) {
      // The conversion does not change any value, so `anno` describes the run-time values.  Keep
      // it, because a `@DoubleVal` annotation for the same values would lose the fact that they
      // are integers.
      return anno;
    }
    return atypeFactory.createResultingAnnotation(type, roundedValues);
  }

  /**
   * Returns true if each element of {@code convertedValues} equals the corresponding element of
   * {@code intValues}; that is, if the conversion that produced {@code convertedValues} from {@code
   * intValues} did not round any value.
   *
   * @param intValues integers
   * @param convertedValues the results of converting {@code intValues} to a floating-point type, in
   *     the same order
   * @return true if converting each of {@code intValues} produced the same value
   */
  private static boolean allConvertExactly(
      List<Long> intValues, List<? extends Number> convertedValues) {
    for (int i = 0; i < intValues.size(); i++) {
      // Converting a float to a double is exact.
      double converted = convertedValues.get(i).doubleValue();
      // `(long) converted` saturates when `converted` is 2^63 or more, which is out of range.
      if (!(converted >= -0x1p63 && converted < 0x1p63 && (long) converted == intValues.get(i))) {
        return false;
      }
    }
    return true;
  }

  @Override
  public TransferResult<CFValue, CFStore> visitLessThan(
      LessThanNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitLessThan(n, p);
    CFStore thenStore = transferResult.getThenStore();
    CFStore elseStore = transferResult.getElseStore();
    List<Boolean> resultValues =
        calculateBinaryComparison(
            n.getLeftOperand(),
            p.getValueOfSubNode(n.getLeftOperand()),
            n.getRightOperand(),
            p.getValueOfSubNode(n.getRightOperand()),
            ComparisonOperators.LESS_THAN,
            thenStore,
            elseStore,
            n.getIsLoopCondition());
    TypeMirror underlyingType = transferResult.getResultValue().getUnderlyingType();
    return createNewResultBoolean(thenStore, elseStore, resultValues, underlyingType);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitLessThanOrEqual(
      LessThanOrEqualNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitLessThanOrEqual(n, p);
    CFStore thenStore = transferResult.getThenStore();
    CFStore elseStore = transferResult.getElseStore();
    List<Boolean> resultValues =
        calculateBinaryComparison(
            n.getLeftOperand(),
            p.getValueOfSubNode(n.getLeftOperand()),
            n.getRightOperand(),
            p.getValueOfSubNode(n.getRightOperand()),
            ComparisonOperators.LESS_THAN_EQ,
            thenStore,
            elseStore,
            n.getIsLoopCondition());
    TypeMirror underlyingType = transferResult.getResultValue().getUnderlyingType();
    return createNewResultBoolean(thenStore, elseStore, resultValues, underlyingType);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitGreaterThan(
      GreaterThanNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitGreaterThan(n, p);
    CFStore thenStore = transferResult.getThenStore();
    CFStore elseStore = transferResult.getElseStore();
    List<Boolean> resultValues =
        calculateBinaryComparison(
            n.getLeftOperand(),
            p.getValueOfSubNode(n.getLeftOperand()),
            n.getRightOperand(),
            p.getValueOfSubNode(n.getRightOperand()),
            ComparisonOperators.GREATER_THAN,
            thenStore,
            elseStore,
            n.getIsLoopCondition());
    TypeMirror underlyingType = transferResult.getResultValue().getUnderlyingType();
    return createNewResultBoolean(thenStore, elseStore, resultValues, underlyingType);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitGreaterThanOrEqual(
      GreaterThanOrEqualNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitGreaterThanOrEqual(n, p);
    CFStore thenStore = transferResult.getThenStore();
    CFStore elseStore = transferResult.getElseStore();
    List<Boolean> resultValues =
        calculateBinaryComparison(
            n.getLeftOperand(),
            p.getValueOfSubNode(n.getLeftOperand()),
            n.getRightOperand(),
            p.getValueOfSubNode(n.getRightOperand()),
            ComparisonOperators.GREATER_THAN_EQ,
            thenStore,
            elseStore,
            n.getIsLoopCondition());
    TypeMirror underlyingType = transferResult.getResultValue().getUnderlyingType();
    return createNewResultBoolean(thenStore, elseStore, resultValues, underlyingType);
  }

  @Override
  protected TransferResult<CFValue, CFStore> strengthenAnnotationOfEqualTo(
      TransferResult<CFValue, CFStore> transferResult,
      Node firstNode,
      Node secondNode,
      @Nullable CFValue firstValue,
      @Nullable CFValue secondValue,
      boolean notEqualTo) {
    if (firstValue == null) {
      return transferResult;
    }
    if (TypesUtils.isNumericPrimitive(firstNode.getType())
        || TypesUtils.isNumericPrimitive(secondNode.getType())) {
      CFStore thenStore = transferResult.getThenStore();
      CFStore elseStore = transferResult.getElseStore();
      // At least one must be a primitive otherwise reference equality is used.
      List<Boolean> resultValues =
          calculateBinaryComparison(
              firstNode,
              firstValue,
              secondNode,
              secondValue,
              notEqualTo ? ComparisonOperators.NOT_EQUAL : ComparisonOperators.EQUAL,
              thenStore,
              elseStore,
              false);
      if (transferResult.getResultValue() == null) {
        // Happens for case labels
        return transferResult;
      }
      TypeMirror underlyingType = transferResult.getResultValue().getUnderlyingType();
      return createNewResultBoolean(thenStore, elseStore, resultValues, underlyingType);
    }
    return super.strengthenAnnotationOfEqualTo(
        transferResult, firstNode, secondNode, firstValue, secondValue, notEqualTo);
  }

  @Override
  protected void processConditionalPostconditions(
      MethodInvocationNode n,
      ExecutableElement methodElement,
      ExpressionTree tree,
      CFStore thenStore,
      CFStore elseStore) {
    // For String.startsWith(String) and String.endsWith(String), refine the minimum length
    // of the receiver to the minimum length of the argument.
    ValueMethodIdentifier methodIdentifier = atypeFactory.getMethodIdentifier();
    if (methodIdentifier.isStartsWithMethod(methodElement)
        || methodIdentifier.isEndsWithMethod(methodElement)) {

      Node argumentNode = n.getArgument(0);
      AnnotationMirror argumentAnno = getArrayOrStringAnnotation(argumentNode);
      int minLength = atypeFactory.getMinLenValue(argumentAnno);
      // Update the annotation of the receiver
      if (minLength != 0) {
        JavaExpression receiver = JavaExpression.fromNode(n.getTarget().getReceiver());

        AnnotationMirror minLenAnno =
            atypeFactory.createArrayLenRangeAnnotation(minLength, Integer.MAX_VALUE);
        thenStore.insertValuePermitNondeterministic(receiver, minLenAnno);
      }
    }

    super.processConditionalPostconditions(n, methodElement, tree, thenStore, elseStore);
  }

  enum ConditionalOperators {
    NOT,
    OR,
    AND;
  }

  /** An array containing all the boolean values: true and false. */
  private static final List<Boolean> ALL_BOOLEANS = Arrays.asList(new Boolean[] {true, false});

  /**
   * Returns the possible values that the expression might evaluate to.
   *
   * @param leftNode the first argument
   * @param rightNode the second argument
   * @param op the boolean operator
   * @param p the transfer input
   * @return the possible values that the expression might evaluate to
   */
  private List<Boolean> calculateConditionalOperator(
      Node leftNode, Node rightNode, ConditionalOperators op, TransferInput<CFValue, CFStore> p) {
    List<Boolean> lefts = getBooleanValues(leftNode, p);
    if (lefts == null) {
      lefts = ALL_BOOLEANS;
    }
    List<Boolean> rights = null;
    if (rightNode != null) {
      rights = getBooleanValues(rightNode, p);
      if (rights == null) {
        rights = ALL_BOOLEANS;
      }
    }
    // This list can contain duplicates.  It is deduplicated later by createBooleanAnnotation.
    List<Boolean> resultValues = new ArrayList<>(2);
    return switch (op) {
      case NOT -> CollectionsP.mapList((Boolean left) -> !left, lefts);
      case OR -> {
        for (Boolean left : lefts) {
          for (Boolean right : rights) {
            resultValues.add(left || right);
          }
        }
        yield resultValues;
      }
      case AND -> {
        for (Boolean left : lefts) {
          for (Boolean right : rights) {
            resultValues.add(left && right);
          }
        }
        yield resultValues;
      }
    };
  }

  @Override
  public TransferResult<CFValue, CFStore> visitEqualTo(
      EqualToNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> res = super.visitEqualTo(n, p);

    Node leftN = n.getLeftOperand();
    Node rightN = n.getRightOperand();
    CFValue leftV = p.getValueOfSubNode(leftN);
    CFValue rightV = p.getValueOfSubNode(rightN);

    // if annotations differ, use the one that is more precise for both
    // sides (and add it to the store if possible)
    res = strengthenAnnotationOfEqualTo(res, leftN, rightN, leftV, rightV, false);
    res = strengthenAnnotationOfEqualTo(res, rightN, leftN, rightV, leftV, false);

    Boolean leftBoolean = getBooleanValue(leftV);
    if (leftBoolean != null) {
      CFValue notLeftV = createBooleanCFValue(!leftBoolean);
      res = strengthenAnnotationOfEqualTo(res, leftN, rightN, notLeftV, rightV, true);
      res = strengthenAnnotationOfEqualTo(res, rightN, leftN, rightV, notLeftV, true);
    }
    Boolean rightBoolean = getBooleanValue(rightV);
    if (rightBoolean != null) {
      CFValue notRightV = createBooleanCFValue(!rightBoolean);
      res = strengthenAnnotationOfEqualTo(res, leftN, rightN, leftV, notRightV, true);
      res = strengthenAnnotationOfEqualTo(res, rightN, leftN, notRightV, leftV, true);
    }

    return res;
  }

  @Override
  public TransferResult<CFValue, CFStore> visitNotEqual(
      NotEqualNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> res = super.visitNotEqual(n, p);

    Node leftN = n.getLeftOperand();
    Node rightN = n.getRightOperand();
    CFValue leftV = p.getValueOfSubNode(leftN);
    CFValue rightV = p.getValueOfSubNode(rightN);

    // if annotations differ, use the one that is more precise for both
    // sides (and add it to the store if possible)
    res = strengthenAnnotationOfEqualTo(res, leftN, rightN, leftV, rightV, true);
    res = strengthenAnnotationOfEqualTo(res, rightN, leftN, rightV, leftV, true);

    Boolean leftBoolean = getBooleanValue(leftV);
    if (leftBoolean != null) {
      CFValue notLeftV = createBooleanCFValue(!leftBoolean);
      res = strengthenAnnotationOfEqualTo(res, leftN, rightN, notLeftV, rightV, false);
      res = strengthenAnnotationOfEqualTo(res, rightN, leftN, rightV, notLeftV, false);
    }
    Boolean rightBoolean = getBooleanValue(rightV);
    if (rightBoolean != null) {
      CFValue notRightV = createBooleanCFValue(!rightBoolean);
      res = strengthenAnnotationOfEqualTo(res, leftN, rightN, leftV, notRightV, false);
      res = strengthenAnnotationOfEqualTo(res, rightN, leftN, notRightV, leftV, false);
    }

    return res;
  }

  @Override
  public TransferResult<CFValue, CFStore> visitConditionalNot(
      ConditionalNotNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitConditionalNot(n, p);
    List<Boolean> resultValues =
        calculateConditionalOperator(n.getOperand(), null, ConditionalOperators.NOT, p);
    return createNewResultBoolean(
        transferResult.getThenStore(),
        transferResult.getElseStore(),
        resultValues,
        transferResult.getResultValue().getUnderlyingType());
  }

  @Override
  public TransferResult<CFValue, CFStore> visitConditionalAnd(
      ConditionalAndNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitConditionalAnd(n, p);
    List<Boolean> resultValues =
        calculateConditionalOperator(
            n.getLeftOperand(), n.getRightOperand(), ConditionalOperators.AND, p);
    return createNewResultBoolean(
        transferResult.getThenStore(),
        transferResult.getElseStore(),
        resultValues,
        transferResult.getResultValue().getUnderlyingType());
  }

  @Override
  public TransferResult<CFValue, CFStore> visitConditionalOr(
      ConditionalOrNode n, TransferInput<CFValue, CFStore> p) {
    TransferResult<CFValue, CFStore> transferResult = super.visitConditionalOr(n, p);
    List<Boolean> resultValues =
        calculateConditionalOperator(
            n.getLeftOperand(), n.getRightOperand(), ConditionalOperators.OR, p);
    return createNewResultBoolean(
        transferResult.getThenStore(),
        transferResult.getElseStore(),
        resultValues,
        transferResult.getResultValue().getUnderlyingType());
  }
}
