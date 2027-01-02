package org.checkerframework.common.value;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;
import org.checkerframework.checker.regex.qual.Regex;
import org.checkerframework.common.basetype.BaseAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.value.qual.ArrayLen;
import org.checkerframework.common.value.qual.ArrayLenRange;
import org.checkerframework.common.value.qual.BoolVal;
import org.checkerframework.common.value.qual.BottomVal;
import org.checkerframework.common.value.qual.DoesNotMatchRegex;
import org.checkerframework.common.value.qual.DoubleVal;
import org.checkerframework.common.value.qual.EnumVal;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntRangeFromGTENegativeOne;
import org.checkerframework.common.value.qual.IntRangeFromNonNegative;
import org.checkerframework.common.value.qual.IntRangeFromPositive;
import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.common.value.qual.MatchesRegex;
import org.checkerframework.common.value.qual.MinLen;
import org.checkerframework.common.value.qual.MinLenFieldInvariant;
import org.checkerframework.common.value.qual.PolyValue;
import org.checkerframework.common.value.qual.StringVal;
import org.checkerframework.common.value.qual.UnknownVal;
import org.checkerframework.common.value.util.NumberUtils;
import org.checkerframework.common.value.util.Range;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.ArrayCreation;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.ValueLiteral;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.DefaultInferredTypesApplier;
import org.checkerframework.framework.type.DefaultTypeHierarchy;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.StructuralEqualityComparer;
import org.checkerframework.framework.type.TypeHierarchy;
import org.checkerframework.framework.type.treeannotator.ListTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.LiteralTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.PropagationTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.framework.type.typeannotator.ListTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.TypeAnnotator;
import org.checkerframework.framework.util.FieldInvariants;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeKindUtils;
import org.checkerframework.javacutil.TypeSystemError;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.ArraySet;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.MapsP;

/** AnnotatedTypeFactory for the Value type system. */
public class ValueAnnotatedTypeFactory extends BaseAnnotatedTypeFactory {
  /** Fully-qualified class name of {@link UnknownVal}. */
  public static final String UNKNOWN_NAME = "org.checkerframework.common.value.qual.UnknownVal";

  /** Fully-qualified class name of {@link BottomVal}. */
  public static final String BOTTOMVAL_NAME = "org.checkerframework.common.value.qual.BottomVal";

  /** Fully-qualified class name of {@link PolyValue}. */
  public static final String POLY_NAME = "org.checkerframework.common.value.qual.PolyValue";

  /** Fully-qualified class name of {@link ArrayLen}. */
  public static final String ARRAYLEN_NAME = "org.checkerframework.common.value.qual.ArrayLen";

  /** Fully-qualified class name of {@link BoolVal}. */
  public static final String BOOLVAL_NAME = "org.checkerframework.common.value.qual.BoolVal";

  /** Fully-qualified class name of {@link DoubleVal}. */
  public static final String DOUBLEVAL_NAME = "org.checkerframework.common.value.qual.DoubleVal";

  /** Fully-qualified class name of {@link IntVal}. */
  public static final String INTVAL_NAME = "org.checkerframework.common.value.qual.IntVal";

  /** Fully-qualified class name of {@link StringVal}. */
  public static final String STRINGVAL_NAME = "org.checkerframework.common.value.qual.StringVal";

  /** Fully-qualified class name of {@link ArrayLenRange}. */
  public static final String ARRAYLENRANGE_NAME =
      "org.checkerframework.common.value.qual.ArrayLenRange";

  /** Fully-qualified class name of {@link IntRange}. */
  public static final String INTRANGE_NAME = "org.checkerframework.common.value.qual.IntRange";

  /** Fully-qualified class name of {@link IntRangeFromGTENegativeOne}. */
  public static final String INTRANGE_FROMGTENEGONE_NAME =
      "org.checkerframework.common.value.qual.IntRangeFromGTENegativeOne";

  /** Fully-qualified class name of {@link IntRangeFromNonNegative}. */
  public static final String INTRANGE_FROMNONNEG_NAME =
      "org.checkerframework.common.value.qual.IntRangeFromNonNegative";

  /** Fully-qualified class name of {@link IntRangeFromPositive}. */
  public static final String INTRANGE_FROMPOS_NAME =
      "org.checkerframework.common.value.qual.IntRangeFromPositive";

  /** Fully-qualified class name of {@link MinLen}. */
  public static final String MINLEN_NAME = "org.checkerframework.common.value.qual.MinLen";

  /** Fully-qualified class name of {@link MatchesRegex}. */
  public static final String MATCHES_REGEX_NAME =
      "org.checkerframework.common.value.qual.MatchesRegex";

  /** Fully-qualified class name of {@link DoesNotMatchRegex}. */
  public static final String DOES_NOT_MATCH_REGEX_NAME =
      "org.checkerframework.common.value.qual.DoesNotMatchRegex";

  /** The maximum number of values allowed in an annotation's array. */
  protected static final int MAX_VALUES = 10;

  /** The top type for this hierarchy. */
  protected final AnnotationMirror UNKNOWNVAL =
      AnnotationBuilder.fromClass(elements, UnknownVal.class);

  /** The bottom type for this hierarchy. */
  protected final AnnotationMirror BOTTOMVAL =
      AnnotationBuilder.fromClass(elements, BottomVal.class);

  /** The canonical @{@link PolyValue} annotation. */
  public final AnnotationMirror POLY = AnnotationBuilder.fromClass(elements, PolyValue.class);

  /** The canonical @{@link BoolVal}(true) annotation. */
  @SuppressWarnings("this-escape")
  public final AnnotationMirror BOOLEAN_TRUE =
      createBooleanAnnotation(Collections.singletonList(true));

  /** The canonical @{@link BoolVal}(false) annotation. */
  @SuppressWarnings("this-escape")
  public final AnnotationMirror BOOLEAN_FALSE =
      createBooleanAnnotation(Collections.singletonList(false));

  /** The value() element/field of an @ArrayLen annotation. */
  protected final ExecutableElement arrayLenValueElement =
      TreeUtils.getMethod(ArrayLen.class, "value", 0, processingEnv);

  /** The from() element/field of an @ArrayLenRange annotation. */
  protected final ExecutableElement arrayLenRangeFromElement =
      TreeUtils.getMethod(ArrayLenRange.class, "from", 0, processingEnv);

  /** The to() element/field of an @ArrayLenRange annotation. */
  protected final ExecutableElement arrayLenRangeToElement =
      TreeUtils.getMethod(ArrayLenRange.class, "to", 0, processingEnv);

  /** The value() element/field of a @BoolVal annotation. */
  protected final ExecutableElement boolValValueElement =
      TreeUtils.getMethod(BoolVal.class, "value", 0, processingEnv);

  /** The value() element/field of a @DoubleVal annotation. */
  protected final ExecutableElement doubleValValueElement =
      TreeUtils.getMethod(DoubleVal.class, "value", 0, processingEnv);

  /** The from() element/field of an @IntRange annotation. */
  protected final ExecutableElement intRangeFromElement =
      TreeUtils.getMethod(IntRange.class, "from", 0, processingEnv);

  /** The to() element/field of an @IntRange annotation. */
  protected final ExecutableElement intRangeToElement =
      TreeUtils.getMethod(IntRange.class, "to", 0, processingEnv);

  /** The value() element/field of an @IntVal annotation. */
  protected final ExecutableElement intValValueElement =
      TreeUtils.getMethod(IntVal.class, "value", 0, processingEnv);

  /** The value() element/field of a @MatchesRegex annotation. */
  public final ExecutableElement matchesRegexValueElement =
      TreeUtils.getMethod(MatchesRegex.class, "value", 0, processingEnv);

  /** The value() element/field of a @DoesNotMatchRegex annotation. */
  public final ExecutableElement doesNotMatchRegexValueElement =
      TreeUtils.getMethod(DoesNotMatchRegex.class, "value", 0, processingEnv);

  /** The value() element/field of a @MinLen annotation. */
  protected final ExecutableElement minLenValueElement =
      TreeUtils.getMethod(MinLen.class, "value", 0, processingEnv);

  /** The field() element/field of a @MinLenFieldInvariant annotation. */
  protected final ExecutableElement minLenFieldInvariantFieldElement =
      TreeUtils.getMethod(MinLenFieldInvariant.class, "field", 0, processingEnv);

  /** The minLen() element/field of a @MinLenFieldInvariant annotation. */
  protected final ExecutableElement minLenFieldInvariantMinLenElement =
      TreeUtils.getMethod(MinLenFieldInvariant.class, "minLen", 0, processingEnv);

  /** The value() element/field of a @StringVal annotation. */
  public final ExecutableElement stringValValueElement =
      TreeUtils.getMethod(StringVal.class, "value", 0, processingEnv);

  /** True if this type factory should report warnings. */
  private final boolean reportEvalWarnings;

  /** Helper class that evaluates statically executable methods, constructors, and fields. */
  // TODO: only used in ValueTreeAnnotator. Should it move there?
  protected final ReflectiveEvaluator evaluator;

  /** Helper class that holds references to special methods. */
  private final ValueMethodIdentifier methods;

  /**
   * Creates a ValueAnnotatedTypeFactory.
   *
   * @param checker the type-checker associated with this type factory
   */
  @SuppressWarnings({
    "StaticAssignmentInConstructor", // static Range.ignoreOverflow is gross
    "this-escape",
    "nullness:method.invocation" // addAliasedTypeAnnotation() is called from a constructor
  })
  public ValueAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);

    reportEvalWarnings = checker.hasOption(ValueChecker.REPORT_EVAL_WARNS);
    Range.ignoreOverflow = checker.hasOption(ValueChecker.IGNORE_RANGE_OVERFLOW);
    evaluator = new ReflectiveEvaluator(checker, this, reportEvalWarnings);

    addAliasedTypeAnnotation("android.support.annotation.IntRange", IntRange.class, true);

    // The actual ArrayLenRange is created by
    // {@link ValueAnnotatedTypeFactory#canonicalAnnotation(AnnotationMirror)};
    // this line just registers the alias. The BottomVal is never used.
    addAliasedTypeAnnotation(MinLen.class, BOTTOMVAL);

    // @Positive is aliased here because @Positive provides useful
    // information about @MinLen annotations.
    // @NonNegative and @GTENegativeOne are aliased similarly so
    // that it's possible to overwrite a function annotated to return
    // @NonNegative with, for instance, a function that returns an @IntVal(0).
    addAliasedTypeAnnotation(
        "org.checkerframework.checker.index.qual.Positive", createIntRangeFromPositive());
    addAliasedTypeAnnotation(
        "org.checkerframework.checker.index.qual.NonNegative", createIntRangeFromNonNegative());
    addAliasedTypeAnnotation(
        "org.checkerframework.checker.index.qual.GTENegativeOne",
        createIntRangeFromGTENegativeOne());
    // Must also alias any alias of three annotations above:
    addAliasedTypeAnnotation(
        "org.checkerframework.checker.index.qual.LengthOf", createIntRangeFromNonNegative());
    addAliasedTypeAnnotation(
        "org.checkerframework.checker.index.qual.IndexFor", createIntRangeFromNonNegative());
    addAliasedTypeAnnotation(
        "org.checkerframework.checker.index.qual.IndexOrHigh", createIntRangeFromNonNegative());
    addAliasedTypeAnnotation(
        "org.checkerframework.checker.index.qual.IndexOrLow", createIntRangeFromGTENegativeOne());
    addAliasedTypeAnnotation(
        "org.checkerframework.checker.index.qual.SubstringIndexFor",
        createIntRangeFromGTENegativeOne());
    addAliasedTypeAnnotation("javax.annotation.Nonnegative", createIntRangeFromNonNegative());

    // PolyLength is syntactic sugar for both @PolySameLen and @PolyValue
    addAliasedTypeAnnotation("org.checkerframework.checker.index.qual.PolyLength", POLY);

    // EnumVal is treated as StringVal internally by the checker.
    addAliasedTypeAnnotation(EnumVal.class, StringVal.class, true);

    methods = new ValueMethodIdentifier(processingEnv);

    if (this.getClass() == ValueAnnotatedTypeFactory.class) {
      this.postInit();
    }
  }

  /** Gets a helper object that holds references to methods with special handling. */
  ValueMethodIdentifier getMethodIdentifier() {
    return methods;
  }

  @Override
  protected void applyInferredAnnotations(AnnotatedTypeMirror type, CFValue inferred) {
    // Inference can widen an IntRange beyond the values possible for the Java type. Change the
    // annotation here so it is no wider than is possible.
    TypeMirror t = inferred.getUnderlyingType();
    AnnotationMirrorSet inferredAnnos = inferred.getAnnotations();
    AnnotationMirror intRange = AnnotationUtils.getAnnotationByName(inferredAnnos, INTRANGE_NAME);
    if (intRange != null && TypeKindUtils.primitiveOrBoxedToTypeKind(t) != null) {
      Range range = getRange(intRange);
      Range newRange = NumberUtils.castRange(t, range);
      if (!newRange.equals(range)) {
        inferredAnnos = AnnotationMirrorSet.singleton(createIntRangeAnnotation(newRange));
      }
    }

    DefaultInferredTypesApplier applier =
        new DefaultInferredTypesApplier(getQualifierHierarchy(), this);
    applier.applyInferredType(type, inferredAnnos, inferred.getUnderlyingType());
  }

  @Override
  public AnnotationMirror canonicalAnnotation(AnnotationMirror anno) {
    // TODO: This old code is probably buggy.  It will be fixed in the future.
    if (AnnotationUtils.areSameByName(anno, MINLEN_NAME)) {
      int from = getMinLenValue(anno);
      return createArrayLenRangeAnnotation(from, Integer.MAX_VALUE);
    }

    return super.canonicalAnnotation(anno);
  }

  @Override
  protected Set<Class<? extends Annotation>> createSupportedTypeQualifiers() {
    // Because the Value Checker includes its own alias annotations,
    // the qualifiers have to be explicitly defined.
    return new LinkedHashSet<>(
        Arrays.asList(
            ArrayLen.class,
            ArrayLenRange.class,
            IntVal.class,
            IntRange.class,
            BoolVal.class,
            StringVal.class,
            MatchesRegex.class,
            DoesNotMatchRegex.class,
            DoubleVal.class,
            BottomVal.class,
            UnknownVal.class,
            IntRangeFromPositive.class,
            IntRangeFromNonNegative.class,
            IntRangeFromGTENegativeOne.class,
            PolyValue.class));
  }

  @Override
  protected CFAnalysis createFlowAnalysis() {
    return new ValueAnalysis(checker, this);
  }

  @Override
  public CFTransfer createFlowTransferFunction(
      CFAbstractAnalysis<CFValue, CFStore, CFTransfer> analysis) {
    return new ValueTransfer(analysis);
  }

  @Override
  protected QualifierHierarchy createQualifierHierarchy() {
    return new ValueQualifierHierarchy(this.getSupportedTypeQualifiers(), this);
  }

  @Override
  protected TypeHierarchy createTypeHierarchy() {
    // This is a lot of code to replace annotations so that annotations that are equivalent
    // qualifiers are the same annotation.
    return new DefaultTypeHierarchy(
        checker,
        getQualifierHierarchy(),
        ignoreRawTypeArguments,
        checker.hasOption("invariantArrays")) {
      @Override
      public StructuralEqualityComparer createEqualityComparer() {
        return new StructuralEqualityComparer(areEqualVisitHistory) {
          @SuppressWarnings("nullness:argument") // neither type is a type variable or wildcard
          @Override
          protected boolean arePrimaryAnnosEqual(
              AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
            type1.replaceAnnotation(
                convertToUnknown(
                    convertSpecialIntRangeToStandardIntRange(
                        type1.getPrimaryAnnotationInHierarchy(UNKNOWNVAL),
                        type1.getUnderlyingType())));
            type2.replaceAnnotation(
                convertToUnknown(
                    convertSpecialIntRangeToStandardIntRange(
                        type2.getPrimaryAnnotationInHierarchy(UNKNOWNVAL),
                        type2.getUnderlyingType())));

            return super.arePrimaryAnnosEqual(type1, type2);
          }
        };
      }
    };
  }

  @Override
  protected TypeAnnotator createTypeAnnotator() {
    return new ListTypeAnnotator(new ValueTypeAnnotator(this), super.createTypeAnnotator());
  }

  @Override
  public @Nullable FieldInvariants getFieldInvariants(TypeElement element) {
    AnnotationMirror fieldInvarAnno = getDeclAnnotation(element, MinLenFieldInvariant.class);
    if (fieldInvarAnno == null) {
      return null;
    }
    List<String> fields =
        AnnotationUtils.getElementValueArray(
            fieldInvarAnno, minLenFieldInvariantFieldElement, String.class);
    List<Integer> minlens =
        AnnotationUtils.getElementValueArray(
            fieldInvarAnno, minLenFieldInvariantMinLenElement, Integer.class);
    List<AnnotationMirror> qualifiers =
        CollectionsP.mapList(
            (Integer minlen) -> createArrayLenRangeAnnotation(minlen, Integer.MAX_VALUE), minlens);

    FieldInvariants superInvariants = super.getFieldInvariants(element);
    return new FieldInvariants(superInvariants, fields, qualifiers, this);
  }

  /**
   * Computes the classes of field invariant annotations; a helper function for {@link
   * #getFieldInvariantDeclarationAnnotations}.
   *
   * @return the classes of field invariant annotations
   */
  private Set<Class<? extends Annotation>> computeFieldInvariantDeclarationAnnotations() {
    // include FieldInvariant so that @MinLenBottom can be used.
    Set<Class<? extends Annotation>> superResult = super.getFieldInvariantDeclarationAnnotations();
    Set<Class<? extends Annotation>> set = new HashSet<>(MapsP.mapCapacity(superResult.size() + 1));
    set.addAll(superResult);
    set.add(MinLenFieldInvariant.class);
    return set;
  }

  /** The classes of field invariant annotations. */
  @SuppressWarnings("this-escape")
  private Set<Class<? extends Annotation>> fieldInvariantDeclarationAnnotations =
      computeFieldInvariantDeclarationAnnotations();

  @Override
  protected Set<Class<? extends Annotation>> getFieldInvariantDeclarationAnnotations() {
    return fieldInvariantDeclarationAnnotations;
  }

  /**
   * Creates array length annotations for the result of the Enum.values() method, which is the
   * number of possible values of the enum.
   *
   * <p>Makes the type of {@code Enum.valueOf(c, s)} be {@code E} if the type of {@code c} is {@code
   * Class<E>}, where {@code E} is a type variable. The declared return type is {@code @PolyValue
   * E}, but a type such as {@code @StringVal("A") E} is not a subtype of {@code E}.
   */
  @Override
  protected ParameterizedExecutableType methodFromUse(
      ExpressionTree tree,
      ExecutableElement methodElt,
      AnnotatedTypeMirror receiverType,
      boolean inferTypeArgs) {

    ParameterizedExecutableType superPair =
        super.methodFromUse(tree, methodElt, receiverType, inferTypeArgs);
    if (ElementUtils.matchesElement(methodElt, "values")
        && methodElt.getEnclosingElement().getKind() == ElementKind.ENUM
        && ElementUtils.isStatic(methodElt)) {
      int count =
          ElementUtils.getEnumConstants((TypeElement) methodElt.getEnclosingElement()).size();
      AnnotationMirror am = createArrayLenAnnotation(Collections.singletonList(count));
      superPair.executableType().getReturnType().replaceAnnotation(am);
    } else if (inferTypeArgs && getMethodIdentifier().isEnumValueOfMethod(methodElt)) {
      AnnotatedExecutableType valueOfType = superPair.executableType();
      AnnotatedTypeMirror returnType = valueOfType.getReturnType();
      if (returnType.getKind() == TypeKind.TYPEVAR
          && valueOfType.getParameterTypes().get(0) instanceof AnnotatedDeclaredType classType
          && classType.getTypeArguments().size() == 1
          && classType.getTypeArguments().get(0) instanceof AnnotatedTypeVariable enumType) {
        replaceAnnotations(enumType.deepCopy(), returnType);
      }
    }
    return superPair;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Converting an integer to {@code float} or {@code double} might round it, so this method
   * rounds the values of an {@code IntVal} annotation, or the bounds of an {@code IntRange}
   * annotation, as the conversion does. For example, if {@code i} is {@code @IntVal(16777217)},
   * then after {@code float f = i;}, {@code f} is {@code @IntVal(16777216)}. The conversion uses
   * the run-time value, even if the annotation writes a negative value as an unsigned number.
   *
   * <p>This method also rounds the annotation of a {@code float} that is widened to {@code double},
   * because the annotation might contain a value that no {@code float} has (see {@link
   * #roundToFloat(AnnotationMirror, TypeMirror)}).
   */
  @Override
  public AnnotationMirrorSet getWidenedAnnotations(
      AnnotationMirrorSet annos, TypeKind typeKind, TypeKind widenedTypeKind) {
    AnnotationMirror anno = convertSpecialIntRangeToStandardIntRange(annos.first(), typeKind);
    if (typeKind == TypeKind.FLOAT) {
      anno = roundToFloat(anno, types.getPrimitiveType(TypeKind.FLOAT));
    } else if (TypeKindUtils.isIntegral(typeKind)
        && TypeKindUtils.isFloatingPoint(widenedTypeKind)) {
      anno = roundIntegers(toRunTimeValues(anno, typeKind), widenedTypeKind);
    }
    return AnnotationMirrorSet.singleton(anno);
  }

  /**
   * Returns an annotation that writes each value that {@code anno} permits as the run-time value,
   * if {@code anno} is an {@link IntVal} or {@link IntRange} annotation; otherwise returns {@code
   * anno}. An annotation can write a negative value as the unsigned number with the same bits. For
   * example, an {@code int} that is {@code @IntVal(4000000001L)} has the run-time value -294967295,
   * so the result is {@code @IntVal(-294967295)}.
   *
   * @param anno an annotation of a value of type {@code kind}
   * @param kind the kind of an integral primitive type
   * @return an annotation for the run-time values that {@code anno} permits; it is {@code anno}
   *     itself if {@code anno} already writes them that way
   */
  /*package-private*/ AnnotationMirror toRunTimeValues(AnnotationMirror anno, TypeKind kind) {
    if (isIntRange(anno)) {
      Range range = getRange(anno);
      if (range == null || range.isNothing()) {
        return anno;
      }
      // Dataflow can widen a bound to that of `long`, which does not write a value of a narrower
      // type.  Replace such a bound by that of the type, so that the other bound is not lost.
      Range everything = Range.create(kind);
      Range bounded =
          Range.createOrNothing(
              range.from == Long.MIN_VALUE ? everything.from : range.from,
              range.to == Long.MAX_VALUE ? everything.to : range.to);
      Range result = (bounded.isNothing() ? range : bounded).reinterpretedAs(kind);
      return result.equals(range) ? anno : createIntRangeAnnotation(result);
    } else if (AnnotationUtils.areSameByName(anno, INTVAL_NAME)) {
      List<Long> values = getIntValues(anno);
      List<Long> result =
          CollectionsP.mapList(
              (Long value) -> Range.create(value, value).reinterpretedAs(kind).from, values);
      return result.equals(values) ? anno : createIntValAnnotation(result);
    } else {
      return anno;
    }
  }

  /**
   * Finds the appropriate value for the {@code from} value of an annotated type mirror containing
   * an {@code IntRange} annotation.
   *
   * @param atm an annotated type mirror that contains an {@code IntRange} annotation
   * @return either the from value from the passed int range annotation, or the minimum value of the
   *     domain of the underlying type (e.g., Integer.MIN_VALUE if the underlying type is int)
   */
  public long getFromValueFromIntRange(AnnotatedTypeMirror atm) {
    TypeMirror type = atm.getUnderlyingType();
    long defaultValue = TypeKindUtils.minValue(toPrimitiveIntegralTypeKind(type));

    AnnotationMirror intRangeAnno = atm.getPrimaryAnnotation(IntRange.class);
    return getIntRangeFromValue(intRangeAnno, defaultValue);
  }

  /**
   * Finds the appropriate value for the {@code to} value of an annotated type mirror containing an
   * {@code IntRange} annotation.
   *
   * @param atm an annotated type mirror that contains an {@code IntRange} annotation
   * @return either the to value from the passed int range annotation, or the maximum value of the
   *     domain of the underlying type (e.g., Integer.MAX_VALUE if the underlying type is int)
   */
  public long getToValueFromIntRange(AnnotatedTypeMirror atm) {
    TypeMirror type = atm.getUnderlyingType();
    long defaultValue = TypeKindUtils.maxValue(toPrimitiveIntegralTypeKind(type));

    AnnotationMirror intRangeAnno = atm.getPrimaryAnnotation(IntRange.class);
    return getIntRangeToValue(intRangeAnno, defaultValue);
  }

  /**
   * Gets the from() element/field out of an IntRange annotation. The from() element/field must
   * exist. Clients should call {@link #getFromValueFromIntRange} if it might not exist.
   *
   * @param intRangeAnno an IntRange annotation
   * @return its from() element/field
   */
  protected long getIntRangeFromValue(AnnotationMirror intRangeAnno) {
    return AnnotationUtils.getElementValueLong(intRangeAnno, intRangeFromElement, Long.MIN_VALUE);
  }

  /**
   * Gets the from() element/field out of an IntRange annotation. The from() element/field must
   * exist. Clients should call {@link #getFromValueFromIntRange} if it might not exist.
   *
   * @param intRangeAnno an IntRange annotation
   * @param defaultValue the value to return if there is no from() element/field
   * @return its from() element/field
   */
  protected long getIntRangeFromValue(AnnotationMirror intRangeAnno, long defaultValue) {
    return AnnotationUtils.getElementValueLong(intRangeAnno, intRangeFromElement, defaultValue);
  }

  /**
   * Gets the to() element/field out of an IntRange annotation. The to() element/field must exist.
   * Clients should call {@link #getToValueFromIntRange} if it might not exist.
   *
   * @param intRangeAnno an IntRange annotation
   * @param defaultValue the value to return if there is no to() element/field
   * @return its to() element/field
   */
  protected long getIntRangeToValue(AnnotationMirror intRangeAnno, long defaultValue) {
    return AnnotationUtils.getElementValueLong(intRangeAnno, intRangeToElement, defaultValue);
  }

  /**
   * Gets the to() element/field out of an IntRange annotation. The to() element/field must exist.
   * Clients should call {@link #getToValueFromIntRange} if it might not exist.
   *
   * @param intRangeAnno an IntRange annotation
   * @return its to() element/field
   */
  protected long getIntRangeToValue(AnnotationMirror intRangeAnno) {
    return AnnotationUtils.getElementValueLong(intRangeAnno, intRangeToElement, Long.MAX_VALUE);
  }

  /**
   * Gets the from() element/field out of an ArrayLenRange annotation.
   *
   * @param anno an ArrayLenRange annotation
   * @return its from() element/field
   */
  protected int getArrayLenRangeFromValue(AnnotationMirror anno) {
    return AnnotationUtils.getElementValueInt(anno, arrayLenRangeFromElement, 0);
  }

  /**
   * Gets the to() element/field out of an ArrayLenRange annotation.
   *
   * @param anno an ArrayLenRange annotation
   * @return its to() element/field
   */
  protected int getArrayLenRangeToValue(AnnotationMirror anno) {
    return AnnotationUtils.getElementValueInt(anno, arrayLenRangeToElement, Integer.MAX_VALUE);
  }

  /**
   * Gets the value() element/field out of a MinLen annotation.
   *
   * @param anno a MinLen annotation
   * @return its value() element/field
   */
  protected int getMinLenValueValue(AnnotationMirror anno) {
    return AnnotationUtils.getElementValueInt(anno, minLenValueElement, 0);
  }

  /**
   * Determines the primitive integral TypeKind for the given integral type.
   *
   * @param type the type to convert, must be an integral type, boxed or primitive
   * @return one of INT, SHORT, BYTE, CHAR, or LONG
   */
  private static TypeKind toPrimitiveIntegralTypeKind(TypeMirror type) {
    TypeKind typeKind = TypeKindUtils.primitiveOrBoxedToTypeKind(type);
    if (typeKind != null && TypeKindUtils.isIntegral(typeKind)) {
      return typeKind;
    }
    throw new TypeSystemError(type.toString() + " expected to be an integral type.");
  }

  /**
   * Gets the values stored in either an ArrayLen annotation (ints) or an IntVal/DoubleVal/etc.
   * annotation (longs), and casts the result to a long.
   *
   * @param anno annotation mirror from which to get values
   * @return the values in {@code anno} cast to longs
   */
  /*package-private*/ List<Long> getArrayLenOrIntValue(AnnotationMirror anno) {
    if (AnnotationUtils.areSameByName(anno, ARRAYLEN_NAME)) {
      return CollectionsP.mapList(Integer::longValue, getArrayLength(anno));
    } else {
      return getIntValues(anno);
    }
  }

  @Override
  protected TreeAnnotator createTreeAnnotator() {
    // Don't call super.createTreeAnnotator because it includes the PropagationTreeAnnotator.
    // Only use the PropagationTreeAnnotator for typing new arrays.  The Value Checker
    // computes types differently for all other trees normally typed by the
    // PropagationTreeAnnotator.
    TreeAnnotator arrayCreation =
        new TreeAnnotator(this) {
          PropagationTreeAnnotator propagationTreeAnnotator =
              new PropagationTreeAnnotator(atypeFactory);

          @Override
          public Void visitNewArray(NewArrayTree tree, AnnotatedTypeMirror mirror) {
            return propagationTreeAnnotator.visitNewArray(tree, mirror);
          }
        };
    return new ListTreeAnnotator(
        new ValueTreeAnnotator(this),
        new LiteralTreeAnnotator(this).addStandardLiteralQualifiers(),
        arrayCreation);
  }

  /**
   * Converts {@link IntRangeFromPositive}, {@link IntRangeFromNonNegative}, or {@link
   * IntRangeFromGTENegativeOne} to {@link IntRange}. Any other annotation is just returned.
   *
   * @param anm any annotation mirror
   * @return the int range annotation that is equivalent to {@code anm}, or {@code anm} if one
   *     doesn't exist
   */
  /*package-private*/ AnnotationMirror convertSpecialIntRangeToStandardIntRange(
      AnnotationMirror anm) {
    return convertSpecialIntRangeToStandardIntRange(anm, Long.MAX_VALUE);
  }

  /**
   * Converts {@link IntRangeFromPositive}, {@link IntRangeFromNonNegative}, or {@link
   * IntRangeFromGTENegativeOne} to {@link IntRange}. Any other annotation is just returned.
   *
   * @param anm any annotation mirror
   * @param primitiveKind a primitive TypeKind
   * @return the int range annotation that is equivalent to {@code anm}, or {@code anm} if one
   *     doesn't exist
   */
  /*package-private*/ AnnotationMirror convertSpecialIntRangeToStandardIntRange(
      AnnotationMirror anm, TypeKind primitiveKind) {
    return convertSpecialIntRangeToStandardIntRange(anm, maxValueOf(primitiveKind));
  }

  /**
   * Converts {@link IntRangeFromPositive}, {@link IntRangeFromNonNegative}, or {@link
   * IntRangeFromGTENegativeOne} to {@link IntRange}. Any other annotation is just returned.
   *
   * @param anm any annotation mirror
   * @param typeMirror the Java type on which {@code anm} is written
   * @return the int range annotation that is equivalent to {@code anm}, or {@code anm} if one
   *     doesn't exist
   */
  /*package-private*/ AnnotationMirror convertSpecialIntRangeToStandardIntRange(
      AnnotationMirror anm, TypeMirror typeMirror) {
    return convertSpecialIntRangeToStandardIntRange(anm, maxValueOf(typeMirror));
  }

  /**
   * Returns the largest value of {@code typeMirror} if it is an integral primitive or boxed type,
   * and {@code Long.MAX_VALUE} otherwise.
   *
   * @param typeMirror a type
   * @return the largest value of {@code typeMirror}, or {@code Long.MAX_VALUE}
   */
  private static long maxValueOf(TypeMirror typeMirror) {
    TypeKind primitiveKind = TypeKindUtils.primitiveOrBoxedToTypeKind(typeMirror);
    return primitiveKind == null ? Long.MAX_VALUE : maxValueOf(primitiveKind);
  }

  /**
   * Returns the largest value of {@code primitiveKind} if it is integral, and {@code
   * Long.MAX_VALUE} otherwise.
   *
   * @param primitiveKind a primitive type kind
   * @return the largest value of {@code primitiveKind}, or {@code Long.MAX_VALUE}
   */
  private static long maxValueOf(TypeKind primitiveKind) {
    return TypeKindUtils.isIntegral(primitiveKind)
        ? Range.create(primitiveKind).to
        : Long.MAX_VALUE;
  }

  /**
   * Converts {@link IntRangeFromPositive}, {@link IntRangeFromNonNegative}, or {@link
   * IntRangeFromGTENegativeOne} to {@link IntRange}. Any other annotation is just returned.
   *
   * @param anm any annotation mirror
   * @param max the max value to use
   * @return the int range annotation that is equivalent to {@code anm}, or {@code anm} if one
   *     doesn't exist
   */
  private AnnotationMirror convertSpecialIntRangeToStandardIntRange(
      AnnotationMirror anm, long max) {
    Long from = specialIntRangeFrom(AnnotationUtils.annotationName(anm));
    return from == null ? anm : createIntRangeAnnotation(from, max);
  }

  /**
   * Returns true if {@code anno} is {@link IntRangeFromPositive}, {@link IntRangeFromNonNegative},
   * or {@link IntRangeFromGTENegativeOne}.
   *
   * @param anno an annotation mirror
   * @return true if {@code anno} is a special int range annotation
   */
  /*package-private*/ static boolean isSpecialIntRange(AnnotationMirror anno) {
    return specialIntRangeFrom(AnnotationUtils.annotationName(anno)) != null;
  }

  /**
   * If {@code annotationName} is the name of {@link IntRangeFromPositive}, {@link
   * IntRangeFromNonNegative}, or {@link IntRangeFromGTENegativeOne}, returns the lower bound of the
   * equivalent {@link IntRange}. Otherwise, returns null.
   *
   * @param annotationName the fully-qualified name of an annotation
   * @return the lower bound of the int range that the special int range annotation named {@code
   *     annotationName} is equivalent to, or null if {@code annotationName} does not name a special
   *     int range annotation
   */
  private static @Nullable Long specialIntRangeFrom(String annotationName) {
    return switch (annotationName) {
      case INTRANGE_FROMPOS_NAME -> 1L;
      case INTRANGE_FROMNONNEG_NAME -> 0L;
      case INTRANGE_FROMGTENEGONE_NAME -> -1L;
      default -> null;
    };
  }

  /**
   * Converts each {@link IntRangeFromPositive}, {@link IntRangeFromNonNegative}, and {@link
   * IntRangeFromGTENegativeOne} in {@code annos} to {@link IntRange}. Returns {@code annos} itself
   * if it contains no such annotation.
   *
   * @param annos a set of annotation mirrors
   * @param typeMirror the Java type on which {@code annos} are written
   * @return {@code annos}, with every special int range replaced by the equivalent int range
   */
  /*package-private*/ AnnotationMirrorSet convertSpecialIntRangeToStandardIntRange(
      AnnotationMirrorSet annos, TypeMirror typeMirror) {
    AnnotationMirrorSet result = null;
    // The value of `max` is meaningful only when `result` is non-null.
    long max = Long.MAX_VALUE;
    for (AnnotationMirror anno : annos) {
      Long from = specialIntRangeFrom(AnnotationUtils.annotationName(anno));
      if (from != null) {
        if (result == null) {
          result = new AnnotationMirrorSet(annos);
          max = maxValueOf(typeMirror);
        }
        result.remove(anno);
        result.add(createIntRangeAnnotation(from, max));
      }
    }
    return result == null ? annos : result;
  }

  /**
   * If {@code anno} is equivalent to UnknownVal, returns UnknownVal; otherwise, returns {@code
   * anno}.
   *
   * @param anno any annotation mirror
   * @return UnknownVal if {@code anno} is equivalent to it; otherwise, {@code anno}
   */
  /*package-private*/ AnnotationMirror convertToUnknown(AnnotationMirror anno) {
    if (AnnotationUtils.areSameByName(anno, ARRAYLENRANGE_NAME)) {
      Range range = getRange(anno);
      if (range.from == 0 && range.to >= Integer.MAX_VALUE) {
        return UNKNOWNVAL;
      }
    } else if (AnnotationUtils.areSameByName(anno, INTRANGE_NAME)) {
      Range range = getRange(anno);
      if (range.isLongEverything()) {
        return UNKNOWNVAL;
      }
    }
    return anno;
  }

  /**
   * Returns the estimate for the length of a string or array whose annotated type is {@code type}.
   *
   * @param type annotated type
   * @return the estimate for the length of a string or array whose annotated type is {@code type}.
   */
  /*package-private*/ AnnotationMirror createArrayLengthResultAnnotation(AnnotatedTypeMirror type) {
    AnnotationMirror arrayAnno = type.getPrimaryAnnotationInHierarchy(UNKNOWNVAL);
    switch (AnnotationUtils.annotationName(arrayAnno)) {
      case ARRAYLEN_NAME -> {
        // array.length, where array : @ArrayLen(x)
        List<Integer> lengths = getArrayLength(arrayAnno);
        return createNumberAnnotationMirror(new ArrayList<>(lengths));
      }
      case ARRAYLENRANGE_NAME -> {
        // array.length, where array : @ArrayLenRange(x)
        Range range = getRange(arrayAnno);
        return createIntRangeAnnotation(range);
      }
      case STRINGVAL_NAME -> {
        List<String> strings = getStringValues(arrayAnno);
        List<Integer> lengthsS = ValueCheckerUtils.getLengthsForStringValues(strings);
        return createNumberAnnotationMirror(new ArrayList<>(lengthsS));
      }
      default -> {
        return createIntRangeAnnotation(0, Integer.MAX_VALUE);
      }
    }
  }

  /**
   * Returns a constant value annotation with the {@code value}. The class of the annotation
   * reflects the {@code resultType} given.
   *
   * @param resultType used to select which kind of value annotation is returned
   * @param value value to use
   * @return a constant value annotation with the {@code value}
   */
  /*package-private*/ AnnotationMirror createResultingAnnotation(
      TypeMirror resultType, Object value) {
    return createResultingAnnotation(resultType, Collections.singletonList(value));
  }

  /**
   * Returns a constant value annotation with the {@code values}. The class of the annotation
   * reflects the {@code resultType} given.
   *
   * @param resultType used to select which kind of value annotation is returned
   * @param values a homogeneous list: every element of it has the same class
   * @return a constant value annotation with the {@code values}
   */
  /*package-private*/ AnnotationMirror createResultingAnnotation(
      TypeMirror resultType, List<?> values) {
    if (values == null) {
      return UNKNOWNVAL;
    }
    // For some reason the list of values can contain null, so remove every null
    // so that none causes a NPE elsewhere.
    // Remove them from a copy, because `values` might be unmodifiable.
    if (values.stream().anyMatch(Objects::isNull)) {
      values = new ArrayList<>(values);
      values.removeIf(Objects::isNull);
    }
    if (values.isEmpty()) {
      return BOTTOMVAL;
    }

    if (TypesUtils.isString(resultType)) {
      List<String> stringVals = CollectionsP.mapList((Object o) -> (String) o, values);
      return createStringAnnotation(stringVals);
    } else if (TypesUtils.getClassFromType(resultType) == char[].class) {
      List<String> stringVals =
          CollectionsP.mapList(
              o -> {
                if (o instanceof char[] ca) {
                  return new String(ca);
                } else {
                  return o.toString();
                }
              },
              values);
      return createStringAnnotation(stringVals);
    }

    TypeKind primitiveKind = TypeKindUtils.primitiveOrBoxedToTypeKind(resultType);
    if (primitiveKind == null) {
      return UNKNOWNVAL;
    }

    switch (primitiveKind) {
      case BOOLEAN -> {
        List<Boolean> boolVals = CollectionsP.mapList((Object o) -> (Boolean) o, values);
        return createBooleanAnnotation(boolVals);
      }
      case DOUBLE, FLOAT, INT, LONG, SHORT, BYTE -> {
        List<Number> numberVals = new ArrayList<>(values.size());
        List<Character> characterVals = new ArrayList<>(values.size());
        for (Object o : values) {
          if (o instanceof Character ch) {
            characterVals.add(ch);
          } else {
            numberVals.add((Number) o);
          }
        }
        if (numberVals.isEmpty()) {
          // Every value in the list is a Character.
          return createCharAnnotation(characterVals);
        }
        return createNumberAnnotationMirror(new ArrayList<>(numberVals));
      }
      case CHAR -> {
        List<Character> charVals = new ArrayList<>(values.size());
        for (Object o : values) {
          if (o instanceof Number num) {
            charVals.add((char) num.intValue());
          } else {
            charVals.add((char) o);
          }
        }
        return createCharAnnotation(charVals);
      }
      default -> throw new UnsupportedOperationException("Unexpected kind:" + resultType);
    }
  }

  /**
   * Returns the annotation of the result of casting a value whose annotation is {@code exprAnno} to
   * {@code castType}. For example, if {@code exprAnno} is {@code @IntRange(from = 200, to = 210)}
   * and {@code castType} is {@code byte}, the result is {@code @IntRange(from = -56, to = -46)}.
   *
   * <p>The result is {@link UnknownVal} for a cast that always fails at run time because the value
   * does not have type {@code castType}, such as {@code (Integer) o} where {@code o} is a
   * {@code @StringVal("a") Object}.
   *
   * <p>A cast of an integer to {@code float} or {@code double} converts the run-time value, even if
   * the annotation writes a negative value as an unsigned number. For example, if {@code exprAnno}
   * is {@code @IntVal(200)}, {@code exprType} is {@code byte}, and {@code castType} is {@code
   * double}, the result is {@code @DoubleVal(-56)}.
   *
   * @param exprAnno an annotation of a value that a cast converts
   * @param exprType the type of the value that the cast converts
   * @param castType the type that the cast converts the value to
   * @param isUnsigned true if the cast treats {@code castType} as unsigned, as in {@code (@Unsigned
   *     byte) i}
   * @return the annotation of the result of casting a value whose annotation is {@code exprAnno} to
   *     {@code castType}
   */
  /*package-private*/ AnnotationMirror getCastResultAnnotation(
      AnnotationMirror exprAnno, TypeMirror exprType, TypeMirror castType, boolean isUnsigned) {
    if (!isCompatibleWithCast(exprAnno, castType)) {
      return UNKNOWNVAL;
    }
    exprAnno = saturateToInt(exprAnno, exprType, castType);
    exprAnno = toRunTimeValuesIfCastToFloatingPoint(exprAnno, exprType, castType);
    Range range = isIntRange(exprAnno) ? getRange(exprAnno) : null;
    if (TypesUtils.isString(castType) || castType.getKind() == TypeKind.ARRAY) {
      // Strings and arrays do not allow conversions
      return exprAnno;
    } else if (range != null && range.isWiderThan(MAX_VALUES)) {
      Class<?> castClass = TypesUtils.getClassFromType(castType);
      if (castClass == String.class) {
        return UNKNOWNVAL;
      } else {
        return createIntRangeAnnotation(convertRange(range, exprType, castType));
      }
    } else {
      List<?> values =
          ValueCheckerUtils.getValuesCastedToType(exprAnno, castType, isUnsigned, this);
      return createResultingAnnotation(castType, values);
    }
  }

  /**
   * Returns the range of the values that casting each value in {@code range} from {@code exprType}
   * to {@code castType} produces. A cast to {@code float} or {@code double} rounds a value that the
   * type cannot represent. For example, if {@code range} is [16777217, 16777300], then a cast from
   * {@code int} to {@code float} produces [16777216, 16777300], but a cast from {@code float} to
   * {@code float} or {@code double} produces {@code range}, because that cast changes no value.
   *
   * <p>A cast that does not change an integral primitive type, such as from {@code byte} to {@code
   * byte}, changes no bits, so the result writes each value as the run-time value.
   *
   * <p>If {@code exprType} is a boxed primitive or a type variable whose bound is a boxed
   * primitive, then the cast unboxes the value and converts the result. If {@code exprType} is any
   * other reference type, such as {@code Object}, then a cast to {@code float} succeeds only if the
   * value is a {@code Float}, so the cast changes no value; likewise for {@code double}.
   *
   * @param range the range of a value that a cast converts
   * @param exprType the type of the value that the cast converts
   * @param castType the numeric type that the cast converts the value to
   * @return the range of the values that casting each value in {@code range} from {@code exprType}
   *     to {@code castType} produces
   */
  private static Range convertRange(Range range, TypeMirror exprType, TypeMirror castType) {
    TypeKind exprKind = TypeKindUtils.primitiveOrBoxedToTypeKind(exprType);
    TypeKind castKind = TypeKindUtils.primitiveOrBoxedToTypeKind(castType);
    if (exprKind == null) {
      // The cast is a checked cast followed by unboxing, neither of which changes a value.
      return NumberUtils.castRange(castType, range);
    } else if (castKind == exprKind && TypeKindUtils.isIntegral(exprKind)) {
      // A cast that does not change the primitive type, such as `(@Signed byte) b` for a `byte
      // b`, does not change any bits, so it cannot overflow.
      return range.reinterpretedAs(exprKind);
    } else if (castKind == TypeKind.FLOAT && exprKind != TypeKind.FLOAT) {
      return range.floatRange();
    } else if (castKind == TypeKind.DOUBLE
        && exprKind != TypeKind.FLOAT
        && exprKind != TypeKind.DOUBLE) {
      return range.doubleRange();
    } else {
      return NumberUtils.castRange(castType, range);
    }
  }

  /**
   * Returns an annotation that writes each value that {@code exprAnno} permits as the run-time
   * value (see {@link #toRunTimeValues}), if a cast from {@code exprType} to {@code castType}
   * converts an integer to {@code float} or {@code double}; otherwise returns {@code exprAnno}.
   *
   * @param exprAnno an annotation of a value that a cast converts
   * @param exprType the type of the value that the cast converts
   * @param castType the type that the cast converts the value to
   * @return an annotation for the run-time values that {@code exprAnno} permits, or {@code
   *     exprAnno} if the cast does not convert an integer to a floating-point type
   */
  private AnnotationMirror toRunTimeValuesIfCastToFloatingPoint(
      AnnotationMirror exprAnno, TypeMirror exprType, TypeMirror castType) {
    TypeKind exprKind = TypeKindUtils.primitiveOrBoxedToTypeKind(exprType);
    TypeKind castKind = TypeKindUtils.primitiveOrBoxedToTypeKind(castType);
    if (exprKind == null
        || castKind == null
        || !TypeKindUtils.isIntegral(exprKind)
        || !TypeKindUtils.isFloatingPoint(castKind)) {
      return exprAnno;
    }
    return toRunTimeValues(convertSpecialIntRangeToStandardIntRange(exprAnno, exprKind), exprKind);
  }

  /**
   * Returns true unless {@code castType} is a primitive or boxed type to which no value described
   * by {@code exprAnno} can be cast. For example, returns false if {@code exprAnno} is
   * {@code @StringVal("a")} and {@code castType} is {@code Integer}, or if {@code exprAnno} is
   * {@code @IntVal(1)} and {@code castType} is {@code boolean}.
   *
   * @param exprAnno an annotation of a value that a cast converts
   * @param castType the type that the cast converts the value to
   * @return true unless {@code castType} is a primitive or boxed type to which no value described
   *     by {@code exprAnno} can be cast
   */
  private boolean isCompatibleWithCast(AnnotationMirror exprAnno, TypeMirror castType) {
    TypeKind castKind = TypeKindUtils.primitiveOrBoxedToTypeKind(castType);
    if (castKind == null) {
      return true;
    }
    boolean isBooleanCast = castKind == TypeKind.BOOLEAN;
    return switch (AnnotationUtils.annotationName(exprAnno)) {
      case STRINGVAL_NAME -> false;
      case BOOLVAL_NAME -> isBooleanCast;
      case INTVAL_NAME, DOUBLEVAL_NAME -> !isBooleanCast;
      default -> !(isBooleanCast && isIntRange(exprAnno));
    };
  }

  /**
   * Returns the annotation of the {@code int} value to which Java converts a floating-point value
   * whose annotation is {@code exprAnno}, if a cast from {@code exprType} to {@code castType} makes
   * that conversion; otherwise returns {@code exprAnno}. A cast from a floating-point type to
   * {@code int}, {@code short}, {@code char}, or {@code byte} first converts the value to {@code
   * int}, replacing a value that is too large or too small by {@link Integer#MAX_VALUE} or {@link
   * Integer#MIN_VALUE} (JLS 5.1.3). For example, {@code (int) 4294967296f} is {@link
   * Integer#MAX_VALUE}, but {@code (int) 4294967296L} is 0.
   *
   * <p>This method changes only an {@link IntRange} or {@link IntVal} annotation. A {@link
   * DoubleVal} annotation needs no change, because {@link ValueCheckerUtils#getValuesCastedToType}
   * converts each of its values as Java does.
   *
   * @param exprAnno an annotation of a value that a cast converts
   * @param exprType the type of the value that the cast converts
   * @param castType the type that the cast converts the value to
   * @return the annotation of the {@code int} value to which Java converts the value, or {@code
   *     exprAnno} if the cast does not convert a floating-point value to {@code int}
   */
  private AnnotationMirror saturateToInt(
      AnnotationMirror exprAnno, TypeMirror exprType, TypeMirror castType) {
    TypeKind exprKind = TypeKindUtils.primitiveOrBoxedToTypeKind(exprType);
    TypeKind castKind = TypeKindUtils.primitiveOrBoxedToTypeKind(castType);
    if (exprKind == null
        || castKind == null
        || !TypeKindUtils.isFloatingPoint(exprKind)
        || !TypeKindUtils.isIntegral(castKind)
        || castKind == TypeKind.LONG) {
      return exprAnno;
    }
    if (isIntRange(exprAnno)) {
      Range range = getRange(exprAnno);
      if (range == null || range.isNothing() || range.isWithinInteger()) {
        return exprAnno;
      }
      return createIntRangeAnnotation(Range.create(clampToInt(range.from), clampToInt(range.to)));
    } else if (AnnotationUtils.areSameByName(exprAnno, INTVAL_NAME)) {
      List<Long> values = getIntValues(exprAnno);
      return createIntValAnnotation(
          CollectionsP.mapList(ValueAnnotatedTypeFactory::clampToInt, values));
    } else {
      return exprAnno;
    }
  }

  /**
   * Returns an annotation for the run-time values of a {@code float} expression whose annotation is
   * {@code exprAnno}, if {@code exprType} is {@code float}; otherwise returns {@code exprAnno}.
   *
   * <p>A {@code float} expression can have an annotation with a value that no {@code float} has.
   * For example, a programmer can write {@code @IntVal(16777217) float}, and if {@code i} is
   * {@code @IntVal(16777217)}, the least upper bound for {@code b ? i : 33554432f} is
   * {@code @DoubleVal({16777217, 33554432})}, but {@code (float) 16777217} is 16777216f. This
   * method rounds each value of an {@link IntVal} or {@link DoubleVal} annotation, and each bound
   * of an {@link IntRange} annotation, to {@code float}. Rounding is monotonic, so the rounded
   * range contains the rounded value of each value in the range. A {@link DoubleVal} value that
   * might be a {@code long} that was already rounded to {@code double} can round to either of two
   * {@code float}s, and the result contains both. An annotation whose values are all represented
   * exactly is returned unchanged.
   *
   * @param exprAnno the annotation of an expression
   * @param exprType the type of the expression
   * @return an annotation for the run-time values of the expression
   */
  /*package-private*/ AnnotationMirror roundToFloat(
      AnnotationMirror exprAnno, TypeMirror exprType) {
    if (TypeKindUtils.primitiveOrBoxedToTypeKind(exprType) != TypeKind.FLOAT) {
      return exprAnno;
    }
    if (AnnotationUtils.areSameByName(exprAnno, DOUBLEVAL_NAME)) {
      List<Double> values = getDoubleValues(exprAnno);
      List<Double> rounded = new ArrayList<>(values.size());
      for (Double v : values) {
        double dv = v;
        float f = (float) dv;
        rounded.add((double) f);
        // A value might be a `long` that a join already rounded to `double`, as for `b ? l : 0f`
        // where `l` is a `long`.  Rounding the `long` to `double` and then to `float` can differ
        // from rounding it to `float` directly, but only if the `double` is halfway between two
        // `float`s, and only if the `long` is not exactly representable as a `double`.  In that
        // case, the run-time value might be either `float`, so include both.
        if (Math.abs(dv) > 0x1p53 && Math.abs(dv) <= 0x1p63 && (double) f != dv) {
          float other = Math.nextAfter(f, dv);
          if (dv - (double) f == (double) other - dv) {
            rounded.add((double) other);
          }
        }
      }
      if (rounded.equals(values)) {
        return exprAnno;
      }
      return createDoubleValAnnotation(rounded);
    } else {
      return roundIntegers(exprAnno, TypeKind.FLOAT);
    }
  }

  /**
   * Returns an annotation for the run-time values of an expression of type {@code exprType} whose
   * annotation is {@code exprAnno}, if {@code exprType} is {@code float} or {@code double};
   * otherwise returns {@code exprAnno}. The annotation of a floating-point expression might have a
   * value that its type cannot represent; see {@link #roundToFloat(AnnotationMirror, TypeMirror)}.
   *
   * @param exprAnno the annotation of an expression
   * @param exprType the type of the expression
   * @return an annotation for the run-time values of the expression
   */
  /*package-private*/ AnnotationMirror roundToFloatingPoint(
      AnnotationMirror exprAnno, TypeMirror exprType) {
    return TypeKindUtils.primitiveOrBoxedToTypeKind(exprType) == TypeKind.DOUBLE
        ? roundIntegers(exprAnno, TypeKind.DOUBLE)
        : roundToFloat(exprAnno, exprType);
  }

  /**
   * Returns an annotation for the results of converting the integers that {@code anno} permits to
   * the type {@code kind}, if {@code kind} is {@code float} or {@code double} and {@code anno} is
   * an {@link IntVal} or {@link IntRange} annotation; otherwise returns {@code anno}. Rounds each
   * value of an {@link IntVal} annotation and each bound of an {@link IntRange} annotation. If the
   * rounded value is 2<sup>63</sup>, the result represents it by {@link Long#MAX_VALUE}.
   *
   * @param anno an annotation of a value that is converted to {@code kind}
   * @param kind the kind of the type that the value is converted to
   * @return an annotation for the converted values; it is {@code anno} itself if the conversion
   *     does not change the values or bounds of {@code anno}
   */
  private AnnotationMirror roundIntegers(AnnotationMirror anno, TypeKind kind) {
    if (!TypeKindUtils.isFloatingPoint(kind)) {
      return anno;
    }
    if (isIntRange(anno)) {
      Range range = getRange(anno);
      if (range == null) {
        return anno;
      }
      Range rounded = kind == TypeKind.FLOAT ? range.floatRange() : range.doubleRange();
      return rounded.equals(range) ? anno : createIntRangeAnnotation(rounded);
    } else if (AnnotationUtils.areSameByName(anno, INTVAL_NAME)) {
      List<Long> values = getIntValues(anno);
      List<Long> rounded =
          CollectionsP.mapList(
              (Long value) -> kind == TypeKind.FLOAT ? (long) (float) value : (long) (double) value,
              values);
      if (rounded.equals(values)) {
        return anno;
      }
      return createIntValAnnotation(rounded);
    } else {
      return anno;
    }
  }

  /**
   * Returns the {@code int} value nearest to {@code value}.
   *
   * @param value a value
   * @return {@code value} if it is within the range of {@code int}, otherwise {@link
   *     Integer#MAX_VALUE} or {@link Integer#MIN_VALUE}, whichever is nearer to {@code value}
   */
  private static long clampToInt(long value) {
    return Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
  }

  /**
   * Returns an {@link IntVal} or {@link IntRange} annotation using the values. If {@code values} is
   * null, then UnknownVal is returned; if {@code values} is empty, then bottom is returned. If the
   * number of {@code values} is greater than MAX_VALUES, an {@link IntRange} is returned. In other
   * cases, the values are sorted and duplicates are removed before an {@link IntVal} is created.
   *
   * @param values list of longs; duplicates are allowed and the values can be in any order
   * @return an annotation that depends on the values
   */
  public AnnotationMirror createIntValAnnotation(@Nullable List<Long> values) {
    if (values == null) {
      return UNKNOWNVAL;
    }
    if (values.isEmpty()) {
      return BOTTOMVAL;
    }
    values = CollectionsP.withoutDuplicatesSorted(values);
    if (values.size() > MAX_VALUES) {
      long valMin = values.get(0);
      long valMax = values.get(values.size() - 1);
      return createIntRangeAnnotation(valMin, valMax);
    } else {
      AnnotationBuilder builder = new AnnotationBuilder(processingEnv, IntVal.class);
      builder.setValue("value", values);
      return builder.build();
    }
  }

  /**
   * Converts an {@code @IntRange} annotation to an {@code @IntVal} annotation, or to UNKNOWNVAL if
   * the input is too wide to be represented as an {@code @IntVal}.
   *
   * @param intRangeAnno an {@code @IntRange} annotation
   * @return an {@code @IntVal} annotation corresponding to the argument
   */
  public AnnotationMirror convertIntRangeToIntVal(AnnotationMirror intRangeAnno) {
    Range range = getRange(intRangeAnno);
    List<Long> values = ValueCheckerUtils.getValuesFromRange(range, Long.class);
    return createIntValAnnotation(values);
  }

  /**
   * Returns a {@link DoubleVal} annotation using the values. If {@code values} is null, then
   * UnknownVal is returned; if {@code values} is empty, then bottom is returned. The values are
   * sorted and duplicates are removed before the annotation is created.
   *
   * @param values list of doubles; duplicates are allowed and the values can be in any order
   * @return a {@link DoubleVal} annotation using the values
   */
  public AnnotationMirror createDoubleValAnnotation(@Nullable List<Double> values) {
    if (values == null) {
      return UNKNOWNVAL;
    }
    if (values.isEmpty()) {
      return BOTTOMVAL;
    }
    values = CollectionsP.withoutDuplicatesSorted(values);
    if (values.size() > MAX_VALUES) {
      return UNKNOWNVAL;
    } else {
      AnnotationBuilder builder = new AnnotationBuilder(processingEnv, DoubleVal.class);
      builder.setValue("value", values);
      return builder.build();
    }
  }

  /**
   * Converts an {@code @IntVal} annotation to a {@code @DoubleVal} annotation.
   *
   * @param intValAnno an {@code @IntVal} annotation
   * @return a corresponding {@code @DoubleVal} annotation
   */
  /*package-private*/ AnnotationMirror convertIntValToDoubleVal(AnnotationMirror intValAnno) {
    List<Long> intValues = getIntValues(intValAnno);
    return createDoubleValAnnotation(convertLongListToDoubleList(intValues));
  }

  /**
   * Converts a {@code List<Long>} to a {@code List<Double>}.
   *
   * @param intValues a list of long integers
   * @return a list of double floating-point values
   */
  /*package-private*/ List<Double> convertLongListToDoubleList(List<Long> intValues) {
    return CollectionsP.mapList(Long::doubleValue, intValues);
  }

  /**
   * Returns a {@link StringVal} annotation using the values. If {@code values} is null, then
   * UnknownVal is returned; if {@code values} is empty, then bottom is returned. The values are
   * sorted and duplicates are removed before the annotation is created. If values is larger than
   * the max number of values allowed (10 by default), then an {@link ArrayLen} or an {@link
   * ArrayLenRange} annotation is returned.
   *
   * @param values list of strings; duplicates are allowed and the values can be in any order
   * @return a {@link StringVal} annotation using the values
   */
  public AnnotationMirror createStringAnnotation(@Nullable List<String> values) {
    if (values == null) {
      return UNKNOWNVAL;
    }
    if (values.isEmpty()) {
      return BOTTOMVAL;
    }
    values = CollectionsP.withoutDuplicatesSorted(values);
    if (values.size() > MAX_VALUES) {
      // Too many strings are replaced by their lengths
      List<Integer> lengths = ValueCheckerUtils.getLengthsForStringValues(values);
      return createArrayLenAnnotation(lengths);
    } else {
      AnnotationBuilder builder = new AnnotationBuilder(processingEnv, StringVal.class);
      builder.setValue("value", values);
      return builder.build();
    }
  }

  /**
   * Returns an {@link ArrayLen} annotation using the values. If {@code values} is null, then
   * UnknownVal is returned; if {@code values} is empty, then bottom is returned. The values are
   * sorted and duplicates are removed before the annotation is created. If values is larger than
   * the max number of values allowed (10 by default), then an {@link ArrayLenRange} annotation is
   * returned.
   *
   * @param values list of integers; duplicates are allowed and the values can be in any order
   * @return an {@link ArrayLen} annotation using the values
   */
  public AnnotationMirror createArrayLenAnnotation(@Nullable List<Integer> values) {
    if (values == null) {
      return UNKNOWNVAL;
    }
    if (values.isEmpty()) {
      return BOTTOMVAL;
    }
    values = CollectionsP.withoutDuplicatesSorted(values);
    if (values.isEmpty() || Collections.min(values) < 0) {
      return BOTTOMVAL;
    } else if (values.size() > MAX_VALUES) {
      return createArrayLenRangeAnnotation(Collections.min(values), Collections.max(values));
    } else {
      AnnotationBuilder builder = new AnnotationBuilder(processingEnv, ArrayLen.class);
      builder.setValue("value", values);
      return builder.build();
    }
  }

  /**
   * Returns a {@link BoolVal} annotation using the values. If {@code values} is null, then
   * UnknownVal is returned; if {@code values} is empty, then bottom is returned. The values are
   * sorted and duplicates are removed before the annotation is created.
   *
   * @param values list of booleans; duplicates are allowed and the values can be in any order
   * @return a {@link BoolVal} annotation using the values
   */
  public AnnotationMirror createBooleanAnnotation(@Nullable List<Boolean> values) {
    if (values == null) {
      return UNKNOWNVAL;
    }
    if (values.isEmpty()) {
      return BOTTOMVAL;
    }
    values = CollectionsP.withoutDuplicatesSorted(values);
    if (values.size() > MAX_VALUES) {
      return UNKNOWNVAL;
    } else {
      // TODO: This seems wasteful.  Why not create the 3 interesting AnnotationMirrors (with
      // arguments {true}, {false}, and {true, false}, respectively) in advance and return one
      // of them?  (Maybe an advantage of this implementation is that it is identical to
      // some other implementations and therefore might be less error-prone.)
      AnnotationBuilder builder = new AnnotationBuilder(processingEnv, BoolVal.class);
      builder.setValue("value", values);
      return builder.build();
    }
  }

  /**
   * Returns an {@link IntVal} annotation using the values. If {@code values} is null, then
   * UnknownVal is returned; if {@code values} is empty, then bottom is returned. The values are
   * sorted and duplicates are removed before the annotation is created.
   *
   * @param values list of characters; duplicates are allowed and the values can be in any order
   * @return an {@link IntVal} annotation using the values
   */
  public AnnotationMirror createCharAnnotation(@Nullable List<Character> values) {
    if (values == null) {
      return UNKNOWNVAL;
    }
    if (values.isEmpty()) {
      return BOTTOMVAL;
    }
    values = CollectionsP.withoutDuplicatesSorted(values);
    if (values.size() > MAX_VALUES) {
      return UNKNOWNVAL;
    } else {
      List<Long> longValues = CollectionsP.mapList((Character value) -> (long) value, values);
      return createIntValAnnotation(longValues);
    }
  }

  /**
   * Returns a {@link DoubleVal} annotation using the values. If {@code values} is null, then
   * UnknownVal is returned; if {@code values} is empty, then bottom is returned. The values are
   * sorted and duplicates are removed before the annotation is created.
   *
   * @param values list of doubles; duplicates are allowed and the values can be in any order
   * @return a {@link DoubleVal} annotation using the values
   */
  public AnnotationMirror createDoubleAnnotation(@Nullable List<Double> values) {
    if (values == null) {
      return UNKNOWNVAL;
    }
    if (values.isEmpty()) {
      return BOTTOMVAL;
    }
    values = CollectionsP.withoutDuplicatesSorted(values);
    if (values.size() > MAX_VALUES) {
      return UNKNOWNVAL;
    } else {
      return createDoubleValAnnotation(values);
    }
  }

  /**
   * Returns an annotation that represents the given set of values.
   *
   * @param values a homogeneous list: every element of it has the same class. This method does not
   *     modify or store it.
   * @return an annotation that represents the given set of values
   */
  public AnnotationMirror createNumberAnnotationMirror(@Nullable List<Number> values) {
    if (values == null) {
      return UNKNOWNVAL;
    } else if (values.isEmpty()) {
      return BOTTOMVAL;
    }
    Number first = values.get(0);
    if (first instanceof Integer
        || first instanceof Short
        || first instanceof Long
        || first instanceof Byte) {
      List<Long> intValues = CollectionsP.mapList(Number::longValue, values);
      return createIntValAnnotation(intValues);
    } else if (first instanceof Double || first instanceof Float) {
      List<Double> doubleValues = CollectionsP.mapList(Number::doubleValue, values);
      return createDoubleValAnnotation(doubleValues);
    }
    throw new UnsupportedOperationException(
        "ValueAnnotatedTypeFactory: unexpected class: " + first.getClass());
  }

  /**
   * Creates an {@code @IntRange} annotation from the two (inclusive) bounds. Does not return
   * BOTTOMVAL or UNKNOWNVAL.
   *
   * @param from the lower bound
   * @param to the upper bound
   * @return an {@code @IntRange} annotation
   */
  /*package-private*/ AnnotationMirror createIntRangeAnnotation(long from, long to) {
    assert from <= to;
    AnnotationBuilder builder = new AnnotationBuilder(processingEnv, IntRange.class);
    builder.setValue("from", from);
    builder.setValue("to", to);
    return builder.build();
  }

  /**
   * Creates an {@code @IntRange} or {@code @IntVal} annotation from the range. Might return
   * BOTTOMVAL or UNKNOWNVAL.
   *
   * @param range the range to convert to an annotation
   * @return an {@code @IntRange} or {@code @IntVal} annotation for the range, or BOTTOMVAL or
   *     UNKNOWNVAL
   */
  public AnnotationMirror createIntRangeAnnotation(Range range) {
    if (range.isNothing()) {
      return BOTTOMVAL;
    } else if (range.isLongEverything()) {
      return UNKNOWNVAL;
    } else if (range.isWiderThan(MAX_VALUES)) {
      return createIntRangeAnnotation(range.from, range.to);
    } else {
      List<Long> newValues = ValueCheckerUtils.getValuesFromRange(range, Long.class);
      return createIntValAnnotation(newValues);
    }
  }

  /**
   * Creates the special {@link IntRangeFromPositive} annotation, which is only used as an alias for
   * the Index Checker's {@link org.checkerframework.checker.index.qual.Positive} annotation. It is
   * treated everywhere as an IntRange annotation, but is not checked when it appears as the
   * left-hand side of an assignment (because the Lower Bound Checker will check it).
   *
   * @return the {@link IntRangeFromPositive} annotation
   */
  private AnnotationMirror createIntRangeFromPositive() {
    AnnotationBuilder builder = new AnnotationBuilder(processingEnv, IntRangeFromPositive.class);
    return builder.build();
  }

  /**
   * Creates the special {@link IntRangeFromNonNegative} annotation, which is only used as an alias
   * for the Index Checker's {@link org.checkerframework.checker.index.qual.NonNegative} annotation.
   * It is treated everywhere as an IntRange annotation, but is not checked when it appears as the
   * left-hand side of an assignment (because the Lower Bound Checker will check it).
   *
   * @return the {@link IntRangeFromNonNegative} annotation
   */
  private AnnotationMirror createIntRangeFromNonNegative() {
    AnnotationBuilder builder = new AnnotationBuilder(processingEnv, IntRangeFromNonNegative.class);
    return builder.build();
  }

  /**
   * Creates the special {@link IntRangeFromGTENegativeOne} annotation, which is only used as an
   * alias for the Index Checker's {@link org.checkerframework.checker.index.qual.GTENegativeOne}
   * annotation. It is treated everywhere as an IntRange annotation, but is not checked when it
   * appears as the left-hand side of an assignment (because the Lower Bound Checker will check it).
   *
   * @return the {@link IntRangeFromGTENegativeOne} annotation
   */
  private AnnotationMirror createIntRangeFromGTENegativeOne() {
    AnnotationBuilder builder =
        new AnnotationBuilder(processingEnv, IntRangeFromGTENegativeOne.class);
    return builder.build();
  }

  /**
   * Creates an {@code @ArrayLenRange} annotation from the two (inclusive) bounds. Does not return
   * BOTTOMVAL or UNKNOWNVAL.
   */
  public AnnotationMirror createArrayLenRangeAnnotation(int from, int to) {
    assert from <= to;
    AnnotationBuilder builder = new AnnotationBuilder(processingEnv, ArrayLenRange.class);
    builder.setValue("from", from);
    builder.setValue("to", to);
    return builder.build();
  }

  /**
   * Creates an {@code @ArrayLenRange} annotation from the range. Might return BOTTOMVAL or
   * UNKNOWNVAL.
   *
   * @param range the range to convert to an annotation
   * @return an {@code @ArrayLenRange} annotation for the range, or BOTTOMVAL or UNKNOWNVAL
   */
  public AnnotationMirror createArrayLenRangeAnnotation(Range range) {
    if (range.isNothing()) {
      return BOTTOMVAL;
    } else if (range.isLongEverything() || !range.isWithinInteger()) {
      return UNKNOWNVAL;
    } else {
      return createArrayLenRangeAnnotation(
          Long.valueOf(range.from).intValue(), Long.valueOf(range.to).intValue());
    }
  }

  /**
   * Creates a {@code MatchesRegex} annotation for the given regular expressions.
   *
   * @param regexes a list of Java regular expressions
   * @return a MatchesRegex annotation with those values
   */
  public AnnotationMirror createMatchesRegexAnnotation(@Nullable List<@Regex String> regexes) {
    if (regexes == null) {
      return UNKNOWNVAL;
    }
    if (regexes.isEmpty()) {
      return BOTTOMVAL;
    }
    AnnotationBuilder builder = new AnnotationBuilder(processingEnv, MatchesRegex.class);
    builder.setValue("value", regexes.toArray(new String[0]));
    return builder.build();
  }

  /**
   * Creates a {@code DoesNotMatchRegex} annotation for the given regular expressions.
   *
   * @param regexes a list of Java regular expressions
   * @return a DoesNotMatchRegex annotation with those values
   */
  public AnnotationMirror createDoesNotMatchRegexAnnotation(@Nullable List<@Regex String> regexes) {
    if (regexes == null) {
      return BOTTOMVAL;
    }
    if (regexes.isEmpty()) {
      return UNKNOWNVAL;
    }
    AnnotationBuilder builder = new AnnotationBuilder(processingEnv, DoesNotMatchRegex.class);
    builder.setValue("value", regexes.toArray(new String[0]));
    return builder.build();
  }

  /**
   * Converts a {@code @StringVal} annotation to an {@code @ArrayLenRange} annotation.
   *
   * @param stringValAnno a StringVal annotation
   * @return an ArrayLenRange annotation representing the possible lengths of the values of the
   *     given StringVal annotation
   */
  /*package-private*/ AnnotationMirror convertStringValToArrayLenRange(
      AnnotationMirror stringValAnno) {
    List<String> values = getStringValues(stringValAnno);
    List<Integer> lengths = ValueCheckerUtils.getLengthsForStringValues(values);
    return createArrayLenRangeAnnotation(Collections.min(lengths), Collections.max(lengths));
  }

  /**
   * Converts a {@code @StringVal} annotation to an {@code @ArrayLen} annotation. If the
   * {@code @StringVal} annotation contains string values of more than MAX_VALUES distinct lengths,
   * an {@code @ArrayLenRange} annotation is returned instead.
   *
   * @param stringValAnno a {@code @StringVal} annotation
   * @return a corresponding {@code @ArrayLen} annotation
   */
  /*package-private*/ AnnotationMirror convertStringValToArrayLen(AnnotationMirror stringValAnno) {
    List<String> values = getStringValues(stringValAnno);
    return createArrayLenAnnotation(ValueCheckerUtils.getLengthsForStringValues(values));
  }

  /**
   * Converts a {@code StringVal} annotation to a {@code MatchesRegex} annotation that matches
   * exactly the string values listed in the {@code StringVal}.
   *
   * @param stringValAnno a StringVal annotation
   * @return an equivalent MatchesRegex annotation
   */
  /*package-private*/ AnnotationMirror convertStringValToMatchesRegex(
      AnnotationMirror stringValAnno) {
    List<String> values = getStringValues(stringValAnno);
    List<@Regex String> valuesAsRegexes = CollectionsP.mapList(Pattern::quote, values);
    return createMatchesRegexAnnotation(valuesAsRegexes);
  }

  /**
   * Converts an {@code @ArrayLen} annotation to an {@code @ArrayLenRange} annotation.
   *
   * @param arrayLenAnno an ArrayLen annotation
   * @return an ArrayLenRange annotation representing the bounds of the given ArrayLen annotation
   */
  public AnnotationMirror convertArrayLenToArrayLenRange(AnnotationMirror arrayLenAnno) {
    List<Integer> values = getArrayLength(arrayLenAnno);
    return createArrayLenRangeAnnotation(Collections.min(values), Collections.max(values));
  }

  /** Converts an {@code @IntVal} annotation to an {@code @IntRange} annotation. */
  public AnnotationMirror convertIntValToIntRange(AnnotationMirror intValAnno) {
    List<Long> intValues = getIntValues(intValAnno);
    return createIntRangeAnnotation(Collections.min(intValues), Collections.max(intValues));
  }

  /**
   * Returns a {@link Range} bounded by the values specified in the given {@code @Range} annotation.
   * Also returns an appropriate range if an {@code @IntVal} annotation is passed. Returns {@code
   * null} if the annotation is null or if the annotation is not an {@code IntRange}, {@code
   * IntRangeFromPositive}, {@code IntRangeFromNonNegative}, {@code IntRangeFromGTENegativeOne},
   * {@code IntVal}, or {@code ArrayLenRange}.
   *
   * @param rangeAnno a {@code @Range} annotation
   * @return the {@link Range} that the annotation represents
   */
  public @Nullable Range getRange(@Nullable AnnotationMirror rangeAnno) {
    if (rangeAnno == null) {
      return null;
    }
    String name = AnnotationUtils.annotationName(rangeAnno);
    Long from = specialIntRangeFrom(name);
    if (from != null) {
      return Range.create(from, Integer.MAX_VALUE);
    }
    return switch (name) {
      case INTVAL_NAME -> ValueCheckerUtils.getRangeFromValues(getIntValues(rangeAnno));
      case INTRANGE_NAME ->
          // Assume rangeAnno is well-formed, i.e., 'from' is less than or equal to 'to'.
          Range.create(getIntRangeFromValue(rangeAnno), getIntRangeToValue(rangeAnno));
      case ARRAYLENRANGE_NAME ->
          Range.create(getArrayLenRangeFromValue(rangeAnno), getArrayLenRangeToValue(rangeAnno));
      default -> null;
    };
  }

  /**
   * Returns the set of possible values as a sorted list with no duplicate values. Returns the empty
   * list if no values are possible (for dead code). Returns null if any value is possible -- that
   * is, if no estimate can be made -- and this includes when there is no constant-value annotation
   * so the argument is null.
   *
   * <p>The method returns a list of {@code Long} but is named {@code getIntValues} because it
   * supports the {@code @IntVal} annotation.
   *
   * @param intAnno an {@code @IntVal} annotation, or null
   * @return the possible values, deduplicated and sorted
   */
  public @PolyNull List<Long> getIntValues(@PolyNull AnnotationMirror intAnno) {
    if (intAnno == null) {
      return null;
    }
    List<Long> list = AnnotationUtils.getElementValueArray(intAnno, intValValueElement, Long.class);
    list = CollectionsP.withoutDuplicatesSorted(list);
    return list;
  }

  /**
   * Returns the set of possible values as a sorted list with no duplicate values. Returns the empty
   * list if no values are possible (for dead code). Returns null if any value is possible -- that
   * is, if no estimate can be made -- and this includes when there is no constant-value annotation
   * so the argument is null.
   *
   * @param doubleAnno a {@code @DoubleVal} annotation, or null
   * @return the possible values, deduplicated and sorted
   */
  public @PolyNull List<Double> getDoubleValues(@PolyNull AnnotationMirror doubleAnno) {
    if (doubleAnno == null) {
      return null;
    }
    List<Double> list =
        AnnotationUtils.getElementValueArray(doubleAnno, doubleValValueElement, Double.class);
    list = CollectionsP.withoutDuplicatesSorted(list);
    return list;
  }

  /**
   * Returns the set of possible array lengths as a sorted list with no duplicate values. Returns
   * the empty list if no values are possible (for dead code). Returns null if any value is possible
   * -- that is, if no estimate can be made -- and this includes when there is no constant-value
   * annotation so the argument is null.
   *
   * @param arrayAnno an {@code @ArrayLen} annotation, or null
   * @return the possible array lengths, deduplicated and sorted
   */
  public @PolyNull List<Integer> getArrayLength(@PolyNull AnnotationMirror arrayAnno) {
    if (arrayAnno == null) {
      return null;
    }
    List<Integer> list =
        AnnotationUtils.getElementValueArray(arrayAnno, arrayLenValueElement, Integer.class);
    list = CollectionsP.withoutDuplicatesSorted(list);
    return list;
  }

  /**
   * Returns the set of possible values as a sorted list with no duplicate values. Returns the empty
   * list if no values are possible (for dead code). Returns null if any value is possible -- that
   * is, if no estimate can be made -- and this includes when there is no constant-value annotation
   * so the argument is null.
   *
   * @param intAnno an {@code @IntVal} annotation, or null
   * @return the values represented by the given {@code @IntVal} annotation
   */
  public @PolyNull List<Character> getCharValues(@PolyNull AnnotationMirror intAnno) {
    if (intAnno == null) {
      return Collections.emptyList();
    }
    List<Long> intValues =
        AnnotationUtils.getElementValueArray(intAnno, intValValueElement, Long.class);
    List<Character> charValues = CollectionsP.mapList((Long i) -> (char) i.intValue(), intValues);
    Collections.sort(charValues);
    // TODO: Should this be an unmodifiable list?
    return new ArrayList<>(charValues);
  }

  /**
   * Returns the single possible boolean value, or null if there is not exactly one possible value.
   *
   * @see #getBooleanValues
   * @param boolAnno a {@code @BoolVal} annotation, or null
   * @return the single possible boolean value, or null if that is not the case
   */
  public @Nullable Boolean getBooleanValue(@Nullable AnnotationMirror boolAnno) {
    if (boolAnno == null) {
      return null;
    }
    List<Boolean> boolValues =
        AnnotationUtils.getElementValueArray(boolAnno, boolValValueElement, Boolean.class);
    NavigableSet<Boolean> boolSet = new TreeSet<>(boolValues);
    if (boolSet.size() == 1) {
      return boolSet.first();
    }
    return null;
  }

  /**
   * Returns the set of possible boolean values as a sorted list with no duplicate values. Returns
   * the empty list if no values are possible (for dead code). Returns null if any value is possible
   * -- that is, if no estimate can be made -- and this includes when there is no constant-value
   * annotation so the argument is null.
   *
   * @param boolAnno a {@code @BoolVal} annotation, or null
   * @return a singleton or empty list of possible boolean values, or null
   */
  public @Nullable List<Boolean> getBooleanValues(@Nullable AnnotationMirror boolAnno) {
    if (boolAnno == null) {
      return Collections.emptyList();
    }
    List<Boolean> boolValues =
        AnnotationUtils.getElementValueArray(boolAnno, boolValValueElement, Boolean.class);
    if (boolValues.size() < 2) {
      return boolValues;
    }
    // Remove duplicates.
    Set<Boolean> boolSet = new ArraySet<>(2);
    boolSet.addAll(boolValues);
    if (boolSet.size() > 1) {
      // boolSet={true,false};
      return null;
    }
    return new ArrayList<>(boolSet);
  }

  /**
   * Returns the set of possible values as a sorted list with no duplicate values. Returns the empty
   * list if no values are possible (for dead code). Returns null if any value is possible -- that
   * is, if no estimate can be made -- and this includes when there is no constant-value annotation
   * so the argument is null.
   *
   * @param stringAnno a {@code @StringVal} annotation, or null
   * @return the possible values, deduplicated and sorted
   */
  public @PolyNull List<String> getStringValues(@PolyNull AnnotationMirror stringAnno) {
    if (stringAnno == null) {
      return null;
    }
    List<String> list =
        AnnotationUtils.getElementValueArray(stringAnno, stringValValueElement, String.class);
    list = CollectionsP.withoutDuplicatesSorted(list);
    return list;
  }

  /**
   * Returns the set of possible regexes as a sorted list with no duplicate values. Returns the
   * empty list if no values are possible (for dead code). Returns null if any value is possible --
   * that is, if no estimate can be made -- and this includes when there is no @MatchesRegex
   * annotation so the argument is null.
   *
   * @param matchesRegexAnno a {@code @MatchesRegex} annotation, or null
   * @return the possible values, deduplicated and sorted
   */
  public @PolyNull List<String> getMatchesRegexValues(@PolyNull AnnotationMirror matchesRegexAnno) {
    if (matchesRegexAnno == null) {
      return null;
    }
    List<String> list =
        AnnotationUtils.getElementValueArray(
            matchesRegexAnno, matchesRegexValueElement, String.class);
    list = CollectionsP.withoutDuplicatesSorted(list);
    return list;
  }

  /**
   * Returns the set of possible regexes as a sorted list with no duplicate values. Returns the
   * empty list if no values are possible (for dead code). Returns null if any value is possible --
   * that is, if no estimate can be made -- and this includes when there is no @DoesNotMatchRegex
   * annotation so the argument is null.
   *
   * @param doesNotMatchRegexAnno a {@code @DoesNotMatchRegex} annotation, or null
   * @return the possible values, deduplicated and sorted
   */
  public @PolyNull List<String> getDoesNotMatchRegexValues(
      @PolyNull AnnotationMirror doesNotMatchRegexAnno) {
    if (doesNotMatchRegexAnno == null) {
      return null;
    }
    List<String> list =
        AnnotationUtils.getElementValueArray(
            doesNotMatchRegexAnno, doesNotMatchRegexValueElement, String.class);
    list = CollectionsP.withoutDuplicatesSorted(list);
    return list;
  }

  /**
   * Returns true if {@link #isIntRange(AnnotationMirror)} returns true for any annotation in the
   * given set.
   *
   * @param anmSet a set of annotations
   * @return true if any annotation is {@link IntRange} or related
   */
  public boolean isIntRange(AnnotationMirrorSet anmSet) {
    for (AnnotationMirror anm : anmSet) {
      if (isIntRange(anm)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if {@code anno} is an {@link IntRange}, {@link IntRangeFromPositive}, {@link
   * IntRangeFromNonNegative}, or {@link IntRangeFromGTENegativeOne}.
   *
   * @param anno annotation mirror
   * @return true if {@code anno} is an {@link IntRange}, {@link IntRangeFromPositive}, {@link
   *     IntRangeFromNonNegative}, or {@link IntRangeFromGTENegativeOne}
   */
  public boolean isIntRange(AnnotationMirror anno) {
    String name = AnnotationUtils.annotationName(anno);
    return name.equals(INTRANGE_NAME) || specialIntRangeFrom(name) != null;
  }

  public int getMinLenValue(AnnotatedTypeMirror atm) {
    return getMinLenValue(atm.getPrimaryAnnotationInHierarchy(UNKNOWNVAL));
  }

  /**
   * Used to find the maximum length of an array. Returns null if there is no maximum length known,
   * or if the passed annotation is null.
   */
  public @Nullable Integer getMaxLenValue(@Nullable AnnotationMirror annotation) {
    if (annotation == null) {
      return null;
    }
    return switch (AnnotationUtils.annotationName(annotation)) {
      case ARRAYLENRANGE_NAME -> Long.valueOf(getRange(annotation).to).intValue();
      case ARRAYLEN_NAME -> Collections.max(getArrayLength(annotation));
      case STRINGVAL_NAME ->
          Collections.max(ValueCheckerUtils.getLengthsForStringValues(getStringValues(annotation)));
      default -> null;
    };
  }

  /**
   * Finds a minimum length of an array specified by the provided annotation. Returns null if there
   * is no minimum length known, or if the passed annotation is null.
   *
   * <p>Note that this routine handles actual {@link MinLen} annotations, because it is called by
   * {@link ValueAnnotatedTypeFactory#canonicalAnnotation(AnnotationMirror)}, which transforms
   * {@link MinLen} annotations into {@link ArrayLenRange} annotations.
   *
   * @param annotation an annotation
   * @return the minimum length of an array specified by the provided annotation, or null
   */
  private @Nullable Integer getSpecifiedMinLenValue(@Nullable AnnotationMirror annotation) {
    if (annotation == null) {
      return null;
    }
    return switch (AnnotationUtils.annotationName(annotation)) {
      case MINLEN_NAME -> getMinLenValueValue(annotation);
      case ARRAYLENRANGE_NAME -> Long.valueOf(getRange(annotation).from).intValue();
      case ARRAYLEN_NAME -> Collections.min(getArrayLength(annotation));
      case STRINGVAL_NAME ->
          Collections.min(ValueCheckerUtils.getLengthsForStringValues(getStringValues(annotation)));
      default -> null;
    };
  }

  /**
   * Used to find the minimum length of an array, which is useful for array bounds checking. Returns
   * 0 if there is no minimum length known, or if the passed annotation is null.
   *
   * <p>Note that this routine handles actual {@link MinLen} annotations, because it is called by
   * {@link ValueAnnotatedTypeFactory#canonicalAnnotation(AnnotationMirror)}, which transforms
   * {@link MinLen} annotations into {@link ArrayLenRange} annotations.
   *
   * @param annotation an annotation
   * @return the minimum length of an array specified by the provided annotation, or zero
   */
  public int getMinLenValue(@Nullable AnnotationMirror annotation) {
    Integer minLen = getSpecifiedMinLenValue(annotation);
    if (minLen == null || minLen < 0) {
      return 0;
    } else {
      return minLen;
    }
  }

  /**
   * Returns the minimum length of an array.
   *
   * @param annotations the annotations on the array expression
   * @return the minimum length of an array
   */
  public int getMinLenValue(AnnotationMirrorSet annotations) {
    int result = 0;
    for (AnnotationMirror annotation : annotations) {
      Integer minLen = getSpecifiedMinLenValue(annotation);
      if (minLen != null) {
        result = Integer.min(result, minLen);
      }
    }
    if (result < 0) {
      return 0;
    } else {
      return result;
    }
  }

  /**
   * Returns the smallest possible value that an integral annotation might take on. The passed
   * {@code AnnotatedTypeMirror} should contain either an {@code @IntRange} annotation or an
   * {@code @IntVal} annotation. Returns null if it does not.
   *
   * @param atm annotated type
   * @return the smallest possible integral for which the {@code atm} could be the type
   */
  public @Nullable Long getMinimumIntegralValue(AnnotatedTypeMirror atm) {
    AnnotationMirror anm = atm.getPrimaryAnnotationInHierarchy(UNKNOWNVAL);
    if (AnnotationUtils.areSameByName(anm, INTVAL_NAME)) {
      List<Long> possibleValues = getIntValues(anm);
      return Collections.min(possibleValues);
    } else if (isIntRange(anm)) {
      Range range = getRange(anm);
      return range.from;
    }
    return null;
  }

  /**
   * Returns the minimum length of an array expression or 0 if the min length is unknown.
   *
   * @param sequenceExpression a Java expression
   * @param tree expression tree or variable declaration
   * @param currentPath path to local scope
   * @return min length of sequenceExpression or 0
   */
  public int getMinLenFromString(String sequenceExpression, Tree tree, TreePath currentPath) {
    AnnotationMirror lengthAnno;
    JavaExpression expressionObj;
    try {
      expressionObj = parseJavaExpressionString(sequenceExpression, currentPath);
    } catch (JavaExpressionParseException e) {
      // ignore parse errors and return 0.
      return 0;
    }

    if (expressionObj instanceof ValueLiteral sequenceLiteral) {
      Object sequenceLiteralValue = sequenceLiteral.getValue();
      if (sequenceLiteralValue instanceof String s) {
        return s.length();
      }
    } else if (expressionObj instanceof ArrayCreation arrayCreation) {
      // This is only expected to support array creations in varargs methods
      return arrayCreation.getInitializers().size();
    } else if (expressionObj instanceof ArrayAccess) {
      TypeMirror expressionType = expressionObj.getType();
      List<? extends AnnotationMirror> annoList = expressionType.getAnnotationMirrors();
      for (AnnotationMirror anno : annoList) {
        String ANNO_NAME = AnnotationUtils.annotationName(anno);
        if (ANNO_NAME.equals(MINLEN_NAME)) {
          return getMinLenValue(canonicalAnnotation(anno));
        } else if (ANNO_NAME.equals(ARRAYLEN_NAME) || ANNO_NAME.equals(ARRAYLENRANGE_NAME)) {
          return getMinLenValue(anno);
        }
      }
    }

    lengthAnno = getAnnotationFromJavaExpression(expressionObj, tree, ArrayLenRange.class);
    if (lengthAnno == null) {
      lengthAnno = getAnnotationFromJavaExpression(expressionObj, tree, ArrayLen.class);
    }
    if (lengthAnno == null) {
      lengthAnno = getAnnotationFromJavaExpression(expressionObj, tree, StringVal.class);
    }

    if (lengthAnno == null) {
      // Could not find a more precise type, so return 0;
      return 0;
    }

    return getMinLenValue(lengthAnno);
  }

  /**
   * Returns the annotated type mirror for the type of {@code expressionTree} with default
   * annotations applied.
   */
  @Override
  public @Nullable AnnotatedTypeMirror getDummyAssignedTo(ExpressionTree expressionTree) {
    TypeMirror type = TreeUtils.typeOf(expressionTree);
    if (type.getKind() != TypeKind.VOID) {
      AnnotatedTypeMirror atm = type(expressionTree);
      addDefaultAnnotations(atm);
      return atm;
    }
    return null;
  }

  /** A fact about an array, such as its length, cannot be changed via side effects to the array. */
  @Override
  public boolean isImmutable(TypeMirror type) {
    if (type.getKind() == TypeKind.ARRAY) {
      return true;
    }
    return super.isImmutable(type);
  }
}
