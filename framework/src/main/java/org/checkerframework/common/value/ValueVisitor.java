package org.checkerframework.common.value;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.compilermsgs.qual.CompilerMessageKey;
import org.checkerframework.checker.formatter.qual.FormatMethod;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.common.value.qual.IntRangeFromGTENegativeOne;
import org.checkerframework.common.value.qual.IntRangeFromNonNegative;
import org.checkerframework.common.value.qual.IntRangeFromPositive;
import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.common.value.qual.StaticallyExecutable;
import org.checkerframework.common.value.util.NumberUtils;
import org.checkerframework.common.value.util.Range;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.visitor.AnnotatedTypeScanner;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeKindUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/** Visitor for the Constant Value type system. */
public class ValueVisitor extends BaseTypeVisitor<ValueAnnotatedTypeFactory> {

  /**
   * True while {@link #checkTypecastSafety} is checking an {@code @Unsigned} cast. The arguments of
   * {@link #isTypeCastSafe} do not indicate whether the cast is {@code @Unsigned}.
   */
  private boolean checkingUnsignedCast = false;

  /**
   * Creates a ValueVisitor.
   *
   * @param checker the checker that uses this visitor
   */
  public ValueVisitor(BaseTypeChecker checker) {
    super(checker);
  }

  /**
   * ValueVisitor overrides this method so that it does not have to check variables annotated with
   * the {@link IntRangeFromPositive} annotation, the {@link IntRangeFromNonNegative} annotation, or
   * the {@link IntRangeFromGTENegativeOne} annotation. This annotation is only introduced by the
   * Index Checker's lower bound annotations. It is safe to defer checking of these values to the
   * Index Checker because this is only introduced for explicitly-written {@code
   * org.checkerframework.checker.index.qual.Positive}, explicitly-written {@code
   * org.checkerframework.checker.index.qual.NonNegative}, and explicitly-written {@code
   * org.checkerframework.checker.index.qual.GTENegativeOne} annotations, which must be checked by
   * the Lower Bound Checker.
   *
   * @param varType the annotated type of the lvalue (usually a variable)
   * @param valueExp the AST node for the rvalue (the new value)
   * @param errorKey the error message key to use if the check fails
   * @param extraArgs arguments to the error message key, before "found" and "expected" types
   * @return true if the check succeeds, false if an error message was issued
   */
  @Override
  protected boolean commonAssignmentCheck(
      AnnotatedTypeMirror varType,
      ExpressionTree valueExp,
      @CompilerMessageKey String errorKey,
      Object... extraArgs) {

    replaceSpecialIntRangeAnnotations(varType, false);
    return super.commonAssignmentCheck(varType, valueExp, errorKey, extraArgs);
  }

  @Override
  @FormatMethod
  protected boolean commonAssignmentCheck(
      AnnotatedTypeMirror varType,
      AnnotatedTypeMirror valueType,
      Tree errorLocation,
      @CompilerMessageKey String errorKey,
      Object... extraArgs) {

    // If `valueType` is primitive, replace annotations in the bounds of `varType`, because the type
    // hierarchy compares a primitive type to the upper bound of a type variable.
    //
    // If `valueType` is a type variable, replace them only if the bound of `valueType` is
    // `@UnknownVal`, because the type hierarchy requires that two uses of a type variable have the
    // same bounds.  An example is the type of `++t`, whose bounds lack the annotations in the
    // declaration of `T`.
    boolean replaceBounds =
        valueType.getKind().isPrimitive()
            || (valueType.getKind() == TypeKind.TYPEVAR
                && valueType.hasAnnotation(atypeFactory.UNKNOWNVAL));
    replaceSpecialIntRangeAnnotations(varType, replaceBounds);

    // Every `char` is in the range `CHAR_EVERYTHING`.  If both types are type variables, don't
    // annotate `valueType`, because a type such as `@IntRange(from = 0) T` is not a subtype of `T`.
    if ((valueType.getKind().isPrimitive() || varType.getKind() != TypeKind.TYPEVAR)
        && TypeKindUtils.primitiveOrBoxedToTypeKind(valueType.getUnderlyingType()) == TypeKind.CHAR
        && valueType.hasAnnotation(atypeFactory.UNKNOWNVAL)) {
      // Copy `valueType` because it might be part of another type.  For example, when this method
      // checks a type argument against its bound, `valueType` is the type argument `Character`
      // within a type such as `List<Character>`.
      valueType = valueType.deepCopy();
      valueType.replaceAnnotation(atypeFactory.createIntRangeAnnotation(Range.CHAR_EVERYTHING));
    }

    return super.commonAssignmentCheck(varType, valueType, errorLocation, errorKey, extraArgs);
  }

  /**
   * Return types for methods that are annotated with {@code @IntRangeFromX} annotations need to be
   * replaced with {@code @UnknownVal}. See the documentation on {@link
   * #commonAssignmentCheck(AnnotatedTypeMirror, ExpressionTree, String, Object[])
   * commonAssignmentCheck}.
   *
   * <p>A separate override is necessary because checkOverride doesn't actually use the
   * commonAssignmentCheck.
   */
  @Override
  protected boolean checkOverride(
      MethodTree overriderTree,
      AnnotatedTypeMirror.AnnotatedExecutableType overrider,
      AnnotatedTypeMirror.AnnotatedDeclaredType overridingType,
      AnnotatedTypeMirror.AnnotatedExecutableType overridden,
      AnnotatedTypeMirror.AnnotatedDeclaredType overriddenType) {

    replaceSpecialIntRangeAnnotations(overrider, true);
    replaceSpecialIntRangeAnnotations(overridden, true);

    return super.checkOverride(
        overriderTree, overrider, overridingType, overridden, overriddenType);
  }

  /**
   * Replaces any {@code IntRangeFromX} annotations with {@code @UnknownVal}. This is used to
   * prevent these annotations from being required on the left-hand side of assignments.
   *
   * @param varType an annotated type mirror that might contain IntRangeFromX annotations, which
   *     will be used on the lhs of an assignment or pseudo-assignment; side-effected by this method
   * @param replaceBounds true if this method should also replace annotations in the bounds of each
   *     type variable. If a client passes true, then a type variable {@code T} whose bound has an
   *     {@code IntRangeFromX} annotation is not a subtype of the resulting use of {@code T}.
   */
  private void replaceSpecialIntRangeAnnotations(
      AnnotatedTypeMirror varType, boolean replaceBounds) {
    AnnotatedTypeScanner<Void, Void> replaceSpecialIntRangeAnnotations =
        new AnnotatedTypeScanner<>() {
          @Override
          protected Void scan(AnnotatedTypeMirror type, Void p) {
            AnnotationMirror anno = type.getPrimaryAnnotationInHierarchy(atypeFactory.UNKNOWNVAL);
            if (anno != null && ValueAnnotatedTypeFactory.isSpecialIntRange(anno)) {
              type.replaceAnnotation(atypeFactory.UNKNOWNVAL);
            }
            return super.scan(type, p);
          }

          @Override
          public Void visitDeclared(AnnotatedDeclaredType type, Void p) {
            // Don't call super so that the type arguments are not visited.
            if (type.getEnclosingType() != null) {
              scan(type.getEnclosingType(), p);
            }

            return null;
          }

          @Override
          public Void visitTypeVariable(AnnotatedTypeVariable type, Void p) {
            return replaceBounds ? super.visitTypeVariable(type, p) : null;
          }
        };
    replaceSpecialIntRangeAnnotations.visit(varType);
  }

  @Override
  protected ValueAnnotatedTypeFactory createTypeFactory() {
    return new ValueAnnotatedTypeFactory(checker);
  }

  /**
   * Warns about malformed constant-value annotations.
   *
   * <p>Issues an error if any @IntRange annotation has its 'from' value greater than 'to' value.
   *
   * <p>Issues an error if any constant-value annotation has no arguments.
   *
   * <p>Issues a warning if any constant-value annotation has &gt; MAX_VALUES arguments.
   *
   * <p>Issues a warning if any @ArrayLen/@ArrayLenRange annotations contain a negative array
   * length.
   *
   * <p>Issues a warning if any {@literal @}MatchesRegex or {@literal @}DoesNotMatchRegex annotation
   * contains an invalid regular expression.
   */
  /* Implementation note: the ValueTypeAnnotator replaces such invalid annotations with valid ones.
   * Therefore, the usual validation in #validateType cannot perform this validation.
   * These warnings cannot be issued in the ValueAnnotatedTypeFactory, because the conversions
   * might happen multiple times.
   * On the other hand, not all validations can happen here, because only the annotations are
   * available, not the full types.
   * Therefore, some validation is still done in #validateType below.
   */
  @Override
  @SuppressWarnings(
      "regex:argument") // strings from annotations are checked by PatternSyntaxException catch
  public Void visitAnnotation(AnnotationTree tree, Void p) {
    List<? extends ExpressionTree> args = tree.getArguments();

    if (args.isEmpty()) {
      // Nothing to do if there are no annotation arguments.
      return super.visitAnnotation(tree, p);
    }

    AnnotationMirror anno = TreeUtils.annotationFromAnnotationTree(tree);
    switch (AnnotationUtils.annotationName(anno)) {
      case ValueAnnotatedTypeFactory.INTRANGE_NAME -> {
        // If there are 2 arguments, issue an error if from.greater.than.to.
        // If there are fewer than 2 arguments, we needn't worry about this problem because
        // the other argument will be defaulted to Long.MIN_VALUE or Long.MAX_VALUE
        // accordingly.
        if (args.size() == 2) {
          long from = getTypeFactory().getIntRangeFromValue(anno);
          long to = getTypeFactory().getIntRangeToValue(anno);
          if (from > to) {
            checker.reportError(tree, "from.greater.than.to");
            return null;
          }
        }
      }
      case ValueAnnotatedTypeFactory.ARRAYLEN_NAME,
          ValueAnnotatedTypeFactory.BOOLVAL_NAME,
          ValueAnnotatedTypeFactory.DOUBLEVAL_NAME,
          ValueAnnotatedTypeFactory.INTVAL_NAME,
          ValueAnnotatedTypeFactory.STRINGVAL_NAME -> {
        @SuppressWarnings("deprecation") // concrete annotation class is not known
        List<Object> values =
            AnnotationUtils.getElementValueArray(anno, "value", Object.class, false);

        if (values.isEmpty()) {
          checker.reportWarning(tree, "no.values.given");
          return null;
        } else if (values.size() > ValueAnnotatedTypeFactory.MAX_VALUES) {
          checker.reportWarning(
              tree,
              (AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.INTVAL_NAME)
                  ? "too.many.values.given.int"
                  : "too.many.values.given"),
              ValueAnnotatedTypeFactory.MAX_VALUES);
          return null;
        } else if (AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.ARRAYLEN_NAME)) {
          List<Integer> arrayLens = getTypeFactory().getArrayLength(anno);
          if (Collections.min(arrayLens) < 0) {
            checker.reportWarning(tree, "negative.arraylen", Collections.min(arrayLens));
            return null;
          }
        }
      }
      case ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME -> {
        long from = getTypeFactory().getArrayLenRangeFromValue(anno);
        long to = getTypeFactory().getArrayLenRangeToValue(anno);
        if (from > to) {
          checker.reportError(tree, "from.greater.than.to");
          return null;
        } else if (from < 0) {
          checker.reportWarning(tree, "negative.arraylen", from);
          return null;
        }
      }
      case ValueAnnotatedTypeFactory.MATCHES_REGEX_NAME -> {
        List<String> matchesRegexes =
            AnnotationUtils.getElementValueArray(
                anno, atypeFactory.matchesRegexValueElement, String.class);
        for (String regex : matchesRegexes) {
          try {
            Pattern.compile(regex);
          } catch (PatternSyntaxException pse) {
            checker.reportWarning(tree, "invalid.matches.regex", pse.getMessage());
          }
        }
      }
      case ValueAnnotatedTypeFactory.DOES_NOT_MATCH_REGEX_NAME -> {
        List<String> doesNotMatchRegexes =
            AnnotationUtils.getElementValueArray(
                anno, atypeFactory.doesNotMatchRegexValueElement, String.class);
        for (String regex : doesNotMatchRegexes) {
          try {
            Pattern.compile(regex);
          } catch (PatternSyntaxException pse) {
            checker.reportWarning(tree, "invalid.doesnotmatch.regex", pse.getMessage());
          }
        }
      }
      default -> {
        // Do nothing.
      }
    }

    return super.visitAnnotation(tree, p);
  }

  @Override
  public Void visitTypeCast(TypeCastTree tree, Void p) {
    if (tree.getExpression().getKind() == Tree.Kind.NULL_LITERAL) {
      return null;
    }

    AnnotatedTypeMirror castType = atypeFactory.getAnnotatedType(tree);
    AnnotationMirror castAnno = castType.getPrimaryAnnotationInHierarchy(atypeFactory.UNKNOWNVAL);
    AnnotationMirror exprAnno =
        atypeFactory
            .getAnnotatedType(tree.getExpression())
            .getPrimaryAnnotationInHierarchy(atypeFactory.UNKNOWNVAL);

    // It is always legal to cast to an IntRange type that includes all values
    // of the underlying type. Do not warn about such casts.
    // I.e. do not warn if an @IntRange(...) int is casted
    // to a @IntRange(from = Byte.MIN_VALUE, to = Byte.MAX_VALUE byte).
    if (castAnno != null
        && exprAnno != null
        && atypeFactory.isIntRange(castAnno)
        && atypeFactory.isIntRange(exprAnno)) {
      Range castRange = atypeFactory.getRange(castAnno);
      TypeKind castTypeKind = castType.getKind();
      if (castTypeKind == TypeKind.BYTE && castRange.isByteEverything()) {
        return p;
      }
      if (castTypeKind == TypeKind.CHAR && castRange.isCharEverything()) {
        return p;
      }
      if (castTypeKind == TypeKind.SHORT && castRange.isShortEverything()) {
        return p;
      }
      if (castTypeKind == TypeKind.INT && castRange.isIntEverything()) {
        return p;
      }
      if (castTypeKind == TypeKind.LONG && castRange.isLongEverything()) {
        return p;
      }
      if (Range.ignoreOverflow) {
        // Range.ignoreOverflow is only set if this checker is ignoring overflow.
        // In that case, do not warn if the range of the expression encompasses
        // the whole type being casted to (i.e. the warning is actually about overflow).
        Range exprRange = atypeFactory.getRange(exprAnno);
        if (castTypeKind == TypeKind.BYTE
            || castTypeKind == TypeKind.CHAR
            || castTypeKind == TypeKind.SHORT
            || castTypeKind == TypeKind.INT) {
          exprRange = NumberUtils.castRange(castType.getUnderlyingType(), exprRange);
        }
        if (castRange.equals(exprRange)) {
          return p;
        }
      }
    }
    return super.visitTypeCast(tree, p);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation issues no warning for an {@code @Unsigned} cast whose type contains
   * every value that the unsigned conversion can produce.
   */
  @Override
  protected void checkTypecastSafety(TypeCastTree typeCastTree) {
    if (!ValueCheckerUtils.isUnsignedCast(typeCastTree)) {
      super.checkTypecastSafety(typeCastTree);
      return;
    }
    // Use the type as written, not the type of the cast expression.  With -AignoreRangeOverflow,
    // flow-sensitive refinement clips the latter to the signed values of the Java type, as from
    // `@IntRange(from = 0, to = 255) byte` to `@IntRange(from = 0, to = 127) byte`.
    AnnotatedTypeMirror castType =
        atypeFactory.getAnnotatedTypeFromTypeTree(typeCastTree.getType());
    AnnotatedTypeMirror exprType = atypeFactory.getAnnotatedType(typeCastTree.getExpression());
    if (castTypeContainsConvertedValues(castType, exprType, true)) {
      return;
    }
    checkingUnsignedCast = true;
    try {
      super.checkTypecastSafety(typeCastTree);
    } finally {
      checkingUnsignedCast = false;
    }
  }

  /**
   * If the primary annotation of {@code type} is an integer range that is narrow enough to
   * enumerate, returns a copy of {@code type} whose primary annotation is the equivalent
   * {@code @IntVal}. Otherwise, returns {@code type}.
   *
   * <p>A cast wraps each value of an {@code @IntVal}, even if {@link Range#ignoreOverflow} is true.
   *
   * @param type an annotated type
   * @return {@code type}, with a narrow integer range converted to {@code @IntVal}
   */
  private AnnotatedTypeMirror narrowIntRangeToIntVal(AnnotatedTypeMirror type) {
    AnnotationMirror anno = type.getPrimaryAnnotation();
    if (anno == null || !atypeFactory.isIntRange(anno)) {
      return type;
    }
    Range range = atypeFactory.getRange(anno);
    if (range == null || range.isWiderThan(ValueAnnotatedTypeFactory.MAX_VALUES)) {
      return type;
    }
    AnnotatedTypeMirror result = type.deepCopy();
    result.replaceAnnotation(atypeFactory.convertIntRangeToIntVal(anno));
    return result;
  }

  /**
   * Returns true if {@code castType} and {@code exprType} are numeric types and {@code castType}
   * contains every value that converting an {@code exprType} to {@code castType} can produce. For
   * example, {@code (byte) i} where {@code i} is {@code @IntRange(from = 200, to = 210) int}
   * produces a value in {@code @IntRange(from = -56, to = -46) byte}.
   *
   * @param castType the annotated type of a cast
   * @param exprType the annotated type of the expression being cast
   * @param isUnsigned true if the cast treats {@code castType} as unsigned, as in {@code (@Unsigned
   *     byte) i}
   * @return true if {@code castType} and {@code exprType} are numeric types and {@code castType}
   *     contains every value that the conversion can produce
   */
  private boolean castTypeContainsConvertedValues(
      AnnotatedTypeMirror castType, AnnotatedTypeMirror exprType, boolean isUnsigned) {
    TypeMirror castTM = castType.getUnderlyingType();
    TypeMirror exprTM = exprType.getUnderlyingType();
    TypeKind castTypeKind = TypeKindUtils.primitiveOrBoxedToTypeKind(castTM);
    TypeKind exprTypeKind = TypeKindUtils.primitiveOrBoxedToTypeKind(exprTM);
    if (castTypeKind == null
        || exprTypeKind == null
        || !TypeKindUtils.isNumericPrimitive(castTypeKind)
        || !TypeKindUtils.isNumericPrimitive(exprTypeKind)) {
      return false;
    }
    // A type variable use, such as `T` in `<T extends Integer>`, might have no primary annotation.
    AnnotationMirror castAnno = castType.getPrimaryAnnotation();
    AnnotationMirror exprAnno = exprType.getPrimaryAnnotation();
    if (castAnno == null || exprAnno == null) {
      return false;
    }
    AnnotationMirror resultAnno =
        atypeFactory.getCastResultAnnotation(exprAnno, exprTM, castTM, isUnsigned);
    return qualHierarchy.isSubtypeShallow(resultAnno, castTM, castAnno, castTM);
  }

  // At this point, types are like: (@IntVal(-1) byte, @IntVal(255) int) and knowledge of
  // signedness is gone.  So, use castType's underlying type to infer correctness of the
  // cast.  This method returns true for (@IntVal(-1), @IntVal(255)) if the underlying type
  // is `byte`, but not for any other underlying type.
  @Override
  protected boolean isTypeCastSafe(AnnotatedTypeMirror castType, AnnotatedTypeMirror exprType) {
    if (castType instanceof AnnotatedTypeVariable castTypeVar
        && !castType.hasPrimaryAnnotationInHierarchy(atypeFactory.UNKNOWNVAL)
        && !(exprType instanceof AnnotatedTypeVariable exprTypeVar
            && AnnotatedTypes.haveSameDeclaration(types, castTypeVar, exprTypeVar)
            && !exprType.hasPrimaryAnnotationInHierarchy(atypeFactory.UNKNOWNVAL)
            && !exprType.hasAnnotation(atypeFactory.UNKNOWNVAL))) {
      // The Lower Bound Checker checks the IntRangeFromX annotations in the bounds of `castType`.
      // Don't replace them if `exprType` has the same bounds, because then the types are the same.
      castType = castType.deepCopy();
      replaceSpecialIntRangeAnnotations(castType, true);
    }

    TypeKind castTypeKind = TypeKindUtils.primitiveOrBoxedToTypeKind(castType.getUnderlyingType());
    TypeKind exprTypeKind = TypeKindUtils.primitiveOrBoxedToTypeKind(exprType.getUnderlyingType());

    if (castTypeKind == null || exprTypeKind == null) {
      return super.isTypeCastSafe(castType, exprType);
    }

    // The cast is from a numeric type and is to a numeric type.

    // A type variable use, such as `T` in `<T extends Integer>`, might have no primary annotation.
    AnnotationMirror castAnno = castType.getPrimaryAnnotation();
    AnnotationMirror exprAnno = exprType.getPrimaryAnnotation();
    if (castAnno == null || exprAnno == null) {
      return super.isTypeCastSafe(castType, exprType);
    }
    if (castAnno.equals(exprAnno)) {
      return true;
    }

    // The cast is safe if the cast type contains every value that the conversion can produce.
    // This check converts the values as signed values; `checkTypecastSafety` has already converted
    // the values of an `@Unsigned` cast as unsigned values.  An `@Unsigned` cast of a narrow range
    // wraps, so do not let -AignoreRangeOverflow discard the values that overflow.
    AnnotatedTypeMirror typeToConvert =
        checkingUnsignedCast ? narrowIntRangeToIntVal(exprType) : exprType;
    if (castTypeContainsConvertedValues(castType, typeToConvert, false)) {
      return true;
    }

    if (TypeKindUtils.isIntegral(castTypeKind) && TypeKindUtils.isIntegral(exprTypeKind)) {
      if (atypeFactory.areSameByClass(castAnno, IntVal.class)
          && atypeFactory.areSameByClass(exprAnno, IntVal.class)) {
        List<Long> castValues = atypeFactory.getIntValues(castAnno);
        List<Long> exprValues = atypeFactory.getIntValues(exprAnno);
        if (castValues.size() == 1 && exprValues.size() == 1) {
          // Special-case singleton sets for speed.
          return switch (castTypeKind) {
            case BYTE -> castValues.get(0).byteValue() == exprValues.get(0).byteValue();
            case INT -> castValues.get(0).intValue() == exprValues.get(0).intValue();
            case SHORT -> castValues.get(0).shortValue() == exprValues.get(0).shortValue();
            default -> castValues.get(0).longValue() == exprValues.get(0).longValue();
          };
        } else {
          switch (castTypeKind) {
            case BYTE -> {
              TreeSet<Byte> castValuesSet =
                  new TreeSet<>(CollectionsP.mapList(Number::byteValue, castValues));
              TreeSet<Byte> exprValuesSet =
                  new TreeSet<>(CollectionsP.mapList(Number::byteValue, exprValues));
              return CollectionsP.sortedSetContainsAll(castValuesSet, exprValuesSet);
            }
            case INT -> {
              TreeSet<Integer> castValuesSet =
                  new TreeSet<>(CollectionsP.mapList(Number::intValue, castValues));
              TreeSet<Integer> exprValuesSet =
                  new TreeSet<>(CollectionsP.mapList(Number::intValue, exprValues));
              return CollectionsP.sortedSetContainsAll(castValuesSet, exprValuesSet);
            }
            case SHORT -> {
              TreeSet<Short> castValuesSet =
                  new TreeSet<>(CollectionsP.mapList(Number::shortValue, castValues));
              TreeSet<Short> exprValuesSet =
                  new TreeSet<>(CollectionsP.mapList(Number::shortValue, exprValues));
              return CollectionsP.sortedSetContainsAll(castValuesSet, exprValuesSet);
            }
            default -> {
              TreeSet<Long> castValuesSet = new TreeSet<>(castValues);
              TreeSet<Long> exprValuesSet = new TreeSet<>(exprValues);
              return CollectionsP.sortedSetContainsAll(castValuesSet, exprValuesSet);
            }
          }
        }
      }
    }

    // Handle floating-point type casts (double <-> float).
    // When a double is cast to float, precision loss may occur, but this is expected
    // IEEE 754 behavior and should not be flagged as an unsafe cast if the result
    // is the correctly-rounded representation.
    // When a float is cast to double, no precision is lost, so it is always safe.
    if (TypeKindUtils.isFloatingPoint(castTypeKind)
        && TypeKindUtils.isFloatingPoint(exprTypeKind)) {
      if (AnnotationUtils.areSameByName(castAnno, ValueAnnotatedTypeFactory.DOUBLEVAL_NAME)
          && AnnotationUtils.areSameByName(exprAnno, ValueAnnotatedTypeFactory.DOUBLEVAL_NAME)) {

        if (castTypeKind == TypeKind.FLOAT && exprTypeKind == TypeKind.DOUBLE) {
          List<Double> castValues = atypeFactory.getDoubleValues(castAnno);
          List<Double> exprValues = atypeFactory.getDoubleValues(exprAnno);
          if (castValues != null && exprValues != null) {
            // The cast type must contain all the values of the expression type (after rounding).
            // Convert expression values to what they would be after float cast, then check
            // containment.
            TreeSet<Float> castValuesSet =
                new TreeSet<>(CollectionsP.mapList(Number::floatValue, castValues));
            TreeSet<Float> exprValuesSet =
                new TreeSet<>(CollectionsP.mapList(Number::floatValue, exprValues));
            return CollectionsP.sortedSetContainsAll(castValuesSet, exprValuesSet);
          }
        }

        if (castTypeKind == TypeKind.DOUBLE && exprTypeKind == TypeKind.FLOAT) {
          List<Double> castValues = atypeFactory.getDoubleValues(castAnno);
          List<Double> exprValues = atypeFactory.getDoubleValues(exprAnno);
          if (castValues != null && exprValues != null) {
            // The cast type must contain all the values of the expression type.
            // Float-to-double is lossless, so just check containment directly.
            TreeSet<Double> castValuesSet = new TreeSet<>(castValues);
            TreeSet<Double> exprValuesSet = new TreeSet<>(exprValues);
            return CollectionsP.sortedSetContainsAll(castValuesSet, exprValuesSet);
          }
        }
      }
    }

    return super.isTypeCastSafe(castType, exprType);
  }

  /**
   * Issues an error if {@code IntRange(from=x, to=y)} has {@code x>y}. Note that additional checks
   * are performed in {@link #visitAnnotation(AnnotationTree, Void)}.
   *
   * <p>{@inheritDoc}
   */
  @Override
  public boolean validateType(Tree tree, AnnotatedTypeMirror type) {
    replaceSpecialIntRangeAnnotations(type, false);
    if (!super.validateType(tree, type)) {
      return false;
    }

    AnnotationMirror anno = type.getPrimaryAnnotationInHierarchy(atypeFactory.UNKNOWNVAL);
    if (anno == null) {
      // The type is a use of a type variable that has no annotation of its own.  Such a type is
      // valid.  Returning false would suppress checks, such as that of an assignment, without
      // issuing an error.
      return true;
    }

    if (AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.INTRANGE_NAME)) {
      if (TypesUtils.isIntegralPrimitiveOrBoxed(type.getUnderlyingType())) {
        long from = atypeFactory.getFromValueFromIntRange(type);
        long to = atypeFactory.getToValueFromIntRange(type);
        if (from > to) {
          checker.reportError(tree, "from.greater.than.to");
          return false;
        }
      } else {
        TypeMirror utype = type.getUnderlyingType();
        if (!TypesUtils.isObject(utype)
            && !TypesUtils.isDeclaredOfName(utype, "java.lang.Number")
            && !TypesUtils.isFloatingPoint(utype)) {
          checker.reportError(tree, "annotation.intrange.on.noninteger");
          return false;
        }
      }
    } else if (AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME)) {
      long from = getTypeFactory().getArrayLenRangeFromValue(anno);
      long to = getTypeFactory().getArrayLenRangeToValue(anno);
      if (from > to) {
        checker.reportError(tree, "from.greater.than.to");
        return false;
      }
    }

    return true;
  }

  /**
   * Returns true if an expression of the given type can be a compile-time constant value.
   *
   * @param tm a type
   * @return true if an expression of the given type can be a compile-time constant value
   */
  private boolean canBeConstant(TypeMirror tm) {
    return TypesUtils.isPrimitive(tm)
        || TypesUtils.isBoxedPrimitive(tm)
        || TypesUtils.isString(tm)
        || (tm.getKind() == TypeKind.ARRAY && canBeConstant(((ArrayType) tm).getComponentType()));
  }

  @Override
  public void processMethodTree(String className, MethodTree tree) {
    super.processMethodTree(className, tree);

    ExecutableElement method = TreeUtils.elementFromDeclaration(tree);
    if (atypeFactory.getDeclAnnotation(method, StaticallyExecutable.class) != null) {
      // The method is annotated as @StaticallyExecutable.
      if (atypeFactory.getDeclAnnotation(method, Pure.class) == null) {
        checker.reportWarning(tree, "statically.executable.not.pure");
      }
      TypeMirror returnType = method.getReturnType();
      if (returnType.getKind() != TypeKind.VOID && !canBeConstant(returnType)) {
        checker.reportError(tree, "statically.executable.nonconstant.return.type", returnType);
      }

      // Ways to determine the receiver type.
      // 1. This definition of receiverType is null when receiver is implicit and method has
      //    class com.sun.tools.javac.code.Symbol$MethodSymbol.  WHY?
      //        TypeMirror receiverType = method.getReceiverType();
      //    The same is true of TreeUtils.elementFromDeclaration(tree).getReceiverType()
      //    which seems to conflict with ExecutableType's documentation.
      // 2. Can't use the tree, because the receiver might not be explicit.
      // 3. Check whether method is static and use the declaring class.  Doesn't handle all
      //    cases, but handles the most common ones.
      TypeMirror receiverType = method.getReceiverType();
      // If the method is static, issue no warning.  This is incorrect in the case of a
      // constructor or a static method in an inner class.
      if (!ElementUtils.isStatic(method)) {
        receiverType = ElementUtils.getType(ElementUtils.enclosingTypeElement(method));
      }
      if (receiverType != null
          && receiverType.getKind() != TypeKind.NONE
          && !canBeConstant(receiverType)) {
        checker.reportError(
            tree,
            "statically.executable.nonconstant.parameter.type",
            "this (the receiver)",
            returnType);
      }

      for (VariableElement param : method.getParameters()) {
        TypeMirror paramType = param.asType();
        if (paramType.getKind() != TypeKind.NONE && !canBeConstant(paramType)) {
          checker.reportError(
              tree,
              "statically.executable.nonconstant.parameter.type",
              param.getSimpleName().toString(),
              returnType);
        }
      }
    }
  }
}
