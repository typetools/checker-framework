package org.checkerframework.common.value;

import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.regex.qual.Regex;
import org.checkerframework.common.value.util.Range;
import org.checkerframework.framework.type.ElementQualifierHierarchy;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.TypeSystemError;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.RegexUtil;

/** The qualifier hierarchy for the Value type system. */
final class ValueQualifierHierarchy extends ElementQualifierHierarchy {

  // This shadows the same-named field in GenericAnnotatedTypeFactory, but has a more specific
  // type.
  /** The type factory to use. */
  @SuppressWarnings("HidingField")
  private final ValueAnnotatedTypeFactory atypeFactory;

  /**
   * Creates a ValueQualifierHierarchy from the given classes.
   *
   * @param qualifierClasses classes of annotations that are the qualifiers for this hierarchy
   * @param atypeFactory the associated type factory
   */
  ValueQualifierHierarchy(
      Collection<Class<? extends Annotation>> qualifierClasses,
      ValueAnnotatedTypeFactory atypeFactory) {
    super(qualifierClasses, atypeFactory.getElementUtils(), atypeFactory);
    this.atypeFactory = atypeFactory;
  }

  /**
   * Computes greatest lower bound of a @StringVal annotation with another Value Checker annotation.
   *
   * @param stringValAnno annotation of type @StringVal
   * @param otherAnno annotation from the value checker hierarchy
   * @return greatest lower bound of {@code stringValAnno} and {@code otherAnno}
   */
  private AnnotationMirror glbOfStringVal(
      AnnotationMirror stringValAnno, AnnotationMirror otherAnno) {
    List<String> values = atypeFactory.getStringValues(stringValAnno);
    switch (AnnotationUtils.annotationName(otherAnno)) {
      case ValueAnnotatedTypeFactory.STRINGVAL_NAME -> {
        // Intersection of value lists
        List<String> otherValues = atypeFactory.getStringValues(otherAnno);
        values.retainAll(otherValues);
      }
      case ValueAnnotatedTypeFactory.ARRAYLEN_NAME -> {
        // Retain strings of correct lengths
        List<Integer> otherLengths = atypeFactory.getArrayLength(otherAnno);
        ArrayList<String> result = new ArrayList<>(values.size());
        for (String s : values) {
          if (otherLengths.contains(s.length())) {
            result.add(s);
          }
        }
        values = result;
      }
      case ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME -> {
        // Retain strings of lengths from a range
        Range otherRange = atypeFactory.getRange(otherAnno);
        ArrayList<String> range = new ArrayList<>(values.size());
        for (String s : values) {
          if (otherRange.contains(s.length())) {
            range.add(s);
          }
        }
        values = range;
      }
      case ValueAnnotatedTypeFactory.MATCHES_REGEX_NAME -> {
        List<@Regex String> matchesRegexes =
            AnnotationUtils.getElementValueArray(
                otherAnno, atypeFactory.matchesRegexValueElement, String.class);
        // Retain the @StringVal values such that one of the regexes matches it.
        values = RegexUtil.matchesSomeRegex(values, matchesRegexes);
      }
      case ValueAnnotatedTypeFactory.DOES_NOT_MATCH_REGEX_NAME -> {
        List<@Regex String> doesNotMatchRegexes =
            AnnotationUtils.getElementValueArray(
                otherAnno, atypeFactory.doesNotMatchRegexValueElement, String.class);
        // Retain the @StringVal values such that none of the regexes matches it.
        values = RegexUtil.matchesNoRegex(values, doesNotMatchRegexes);
      }
      default -> {
        return atypeFactory.BOTTOMVAL;
      }
    }

    return atypeFactory.createStringAnnotation(values);
  }

  /**
   * Returns the greatest lower bound of {@code a1} and {@code a2} if each is an array length
   * annotation. For example, the greatest lower bound of {@code @ArrayLen({5, 7, 9})} and
   * {@code @ArrayLenRange(from = 6, to = 8)} is {@code @ArrayLen(7)}.
   *
   * @param a1 an annotation from the Value Checker hierarchy
   * @param a2 an annotation from the Value Checker hierarchy
   * @return the greatest lower bound of {@code a1} and {@code a2}, or null if either is neither
   *     {@code @ArrayLen} nor {@code @ArrayLenRange}
   */
  private @Nullable AnnotationMirror glbOfArrayLengths(AnnotationMirror a1, AnnotationMirror a2) {
    return glbOfListsOrRanges(
        a1,
        a2,
        ValueAnnotatedTypeFactory.ARRAYLEN_NAME,
        anno -> AnnotationUtils.areSameByName(anno, ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME),
        atypeFactory::getArrayLength,
        atypeFactory::createArrayLenAnnotation,
        atypeFactory::createArrayLenRangeAnnotation);
  }

  /**
   * Returns the greatest lower bound of {@code a1} and {@code a2} if each is an integral value
   * annotation. For example, the greatest lower bound of {@code @IntVal({5, 7, 9})} and
   * {@code @IntRange(from = 6, to = 20)} is {@code @IntVal({7, 9})}.
   *
   * @param a1 an annotation from the Value Checker hierarchy
   * @param a2 an annotation from the Value Checker hierarchy
   * @return the greatest lower bound of {@code a1} and {@code a2} if both are {@code @IntVal} or an
   *     integer range annotation; null otherwise
   */
  private @Nullable AnnotationMirror glbOfIntegers(AnnotationMirror a1, AnnotationMirror a2) {
    return glbOfListsOrRanges(
        a1,
        a2,
        ValueAnnotatedTypeFactory.INTVAL_NAME,
        atypeFactory::isIntRange,
        atypeFactory::getIntValues,
        atypeFactory::createIntValAnnotation,
        atypeFactory::createIntRangeAnnotation);
  }

  /**
   * Returns the greatest lower bound of {@code a1} and {@code a2} if one is {@code @DoubleVal} and
   * the other is {@code @IntVal} or an integer range annotation. The greatest lower bound is an
   * {@code @IntVal} annotation for the integers that both permit. For example, the greatest lower
   * bound of {@code @IntVal({-1, 1})} and {@code @DoubleVal({0.5, 1.0})} is {@code @IntVal(1)}.
   *
   * <p>If more integers than an {@code @IntVal} annotation holds convert to values of the
   * {@code @DoubleVal}, as the integers from 2<sup>62</sup> - 256 to 2<sup>62</sup> + 512 all
   * convert to 2<sup>62</sup>, then the result is an {@code @IntRange} annotation for the smallest
   * range that contains them. That range is a subtype of the {@code @DoubleVal} if the integers
   * convert to consecutive values of {@code double}, such as a single value. Otherwise, the range
   * contains an integer that converts to no value of the {@code @DoubleVal}, so the result is not a
   * lower bound, but no annotation is both a lower bound and a superset of the integers that both
   * annotations permit. The result is the latter, which keeps dataflow refinement sound.
   *
   * <p>Likewise, 0 is in the result if the {@code @DoubleVal} contains -0.0 and the other
   * annotation permits 0, because {@code -0.0 == 0} is true. Then the result is not a subtype of
   * the {@code @DoubleVal} unless it also contains 0.0, because {@link #isSubtypeQualifiers}
   * distinguishes -0.0 from 0.0.
   *
   * @param a1 an annotation from the Value Checker hierarchy
   * @param a2 an annotation from the Value Checker hierarchy
   * @return the greatest lower bound of {@code a1} and {@code a2} if one is {@code @DoubleVal} and
   *     the other is {@code @IntVal} or an integer range annotation; null otherwise
   */
  private @Nullable AnnotationMirror glbOfIntegersAndDoubles(
      AnnotationMirror a1, AnnotationMirror a2) {
    AnnotationMirror doubles;
    AnnotationMirror integers;
    if (AnnotationUtils.areSameByName(a1, ValueAnnotatedTypeFactory.DOUBLEVAL_NAME)) {
      doubles = a1;
      integers = a2;
    } else if (AnnotationUtils.areSameByName(a2, ValueAnnotatedTypeFactory.DOUBLEVAL_NAME)) {
      doubles = a2;
      integers = a1;
    } else {
      return null;
    }
    boolean integersIsList =
        AnnotationUtils.areSameByName(integers, ValueAnnotatedTypeFactory.INTVAL_NAME);
    if (!integersIsList && !atypeFactory.isIntRange(integers)) {
      return null;
    }
    // An integer is permitted by `doubles` if its conversion to `double` is one of the values of
    // `doubles`, as in `isSubtypeQualifiers`.  So 9007199254740993 is permitted by
    // `@DoubleVal(9007199254740992.0)`.  Also, 0 is permitted by `@DoubleVal(-0.0)`, though
    // `isSubtypeQualifiers` distinguishes 0.0 from -0.0:  a comparison such as `d == -0.0` is true
    // for a `d` whose value is 0, so omitting 0 would make a reachable branch bottom.
    List<Double> doubleValues = atypeFactory.getDoubleValues(doubles);
    boolean permitsNegativeZero = doubleValues.contains(-0.0);
    List<Long> candidates;
    if (integersIsList) {
      candidates = atypeFactory.getIntValues(integers);
    } else {
      Range range = getNonNullRange(integers);
      List<Long> rangeValues = ValueCheckerUtils.getValuesFromRange(range, Long.class);
      if (rangeValues != null) {
        candidates = rangeValues;
      } else {
        // The range is too wide to enumerate.  Use the integers in the range that convert to a
        // value of `doubles`.  A value of `doubles` beyond 2^53 is the conversion of each integer
        // within half the spacing of adjacent doubles from it, not only of `(long) d`.
        candidates = new ArrayList<>();
        for (double d : doubleValues) {
          // No `long` converts to a value beyond 2^63 in magnitude.  Each `long` from 2^63 - 512
          // to `Long.MAX_VALUE` converts to 2^63, for which `(long) d` saturates to
          // `Long.MAX_VALUE`.
          if (d != Math.rint(d) || !(d >= -0x1p63 && d <= 0x1p63)) {
            continue;
          }
          long center = (long) d;
          long halfDown = (long) ((d - Math.nextDown(d)) / 2);
          long halfUp = (long) ((Math.nextUp(d) - d) / 2);
          long from = center < Long.MIN_VALUE + halfDown ? Long.MIN_VALUE : center - halfDown;
          long to = center > Long.MAX_VALUE - halfUp ? Long.MAX_VALUE : center + halfUp;
          from = Math.max(from, range.from);
          to = Math.min(to, range.to);
          for (long l = from; l <= to; l++) {
            if ((double) l == d) {
              candidates.add(l);
            }
            if (l == Long.MAX_VALUE) {
              break;
            }
          }
        }
      }
    }
    Set<Long> result = new LinkedHashSet<>();
    for (Long l : candidates) {
      if (doubleValues.contains(Double.valueOf((double) l)) || (l == 0 && permitsNegativeZero)) {
        result.add(l);
      }
    }
    return atypeFactory.createIntValAnnotation(new ArrayList<>(result));
  }

  /**
   * Returns the greatest lower bound of {@code a1} and {@code a2} if each is a list annotation,
   * such as {@code @IntVal}, or a range annotation of the same kind, such as {@code @IntRange}.
   *
   * @param <T> the type of the integers in a list annotation, such as {@code Long} for
   *     {@code @IntVal}
   * @param a1 an annotation from the Value Checker hierarchy
   * @param a2 an annotation from the Value Checker hierarchy
   * @param listName the fully-qualified name of the list annotation, such as {@code
   *     "org.checkerframework.common.value.qual.IntVal"}
   * @param isRange returns true for a range annotation, such as {@code @IntRange}
   * @param getList returns the integers that a list annotation permits
   * @param createList returns an annotation that permits each integer in a list: a list annotation,
   *     a range annotation if the list has more values than a list annotation holds, or bottom if
   *     the list is empty
   * @param createRange returns an annotation that permits each integer in a range: a range
   *     annotation, a list annotation if the range is narrow, bottom if the range is empty, or
   *     another annotation such as top if no range annotation can represent the range
   * @return the greatest lower bound of {@code a1} and {@code a2} if each is the list annotation
   *     named {@code listName} or a range annotation for which {@code isRange} returns true; null
   *     otherwise
   */
  private <T extends Number> @Nullable AnnotationMirror glbOfListsOrRanges(
      AnnotationMirror a1,
      AnnotationMirror a2,
      String listName,
      Predicate<AnnotationMirror> isRange,
      Function<AnnotationMirror, List<T>> getList,
      Function<List<T>, AnnotationMirror> createList,
      Function<Range, AnnotationMirror> createRange) {
    boolean a1IsList = AnnotationUtils.areSameByName(a1, listName);
    boolean a2IsList = AnnotationUtils.areSameByName(a2, listName);
    boolean a1IsRange = isRange.test(a1);
    boolean a2IsRange = isRange.test(a2);
    if (a1IsRange && a2IsRange) {
      return createRange.apply(getNonNullRange(a1).intersect(getNonNullRange(a2)));
    }

    AnnotationMirror list;
    AnnotationMirror other;
    if (a1IsList && (a2IsList || a2IsRange)) {
      list = a1;
      other = a2;
    } else if (a2IsList && a1IsRange) {
      list = a2;
      other = a1;
    } else {
      return null;
    }
    List<T> result = new ArrayList<>(getList.apply(list));
    if (a1IsList && a2IsList) {
      result.retainAll(getList.apply(other));
    } else {
      Range range = getNonNullRange(other);
      result.removeIf(n -> !range.contains(n.longValue()));
    }
    return createList.apply(result);
  }

  /**
   * Returns the integers that {@code rangeAnno} permits: the lengths for {@code @ArrayLenRange}, or
   * the values for an integer range annotation such as {@code @IntRange}. The range of an
   * annotation such as {@code @IntRangeFromPositive}, which states no upper bound, extends to
   * {@code Long.MAX_VALUE}, as in {@link #isSubtypeQualifiers}.
   *
   * @param rangeAnno an {@code @ArrayLenRange} annotation or an integer range annotation such as
   *     {@code @IntRange}
   * @return the integers that {@code rangeAnno} permits
   */
  @SuppressWarnings("nullness:return") // getRange is non-null for a range annotation
  private Range getNonNullRange(AnnotationMirror rangeAnno) {
    return atypeFactory.getRange(atypeFactory.convertSpecialIntRangeToStandardIntRange(rangeAnno));
  }

  @Override
  public AnnotationMirror greatestLowerBoundQualifiers(AnnotationMirror a1, AnnotationMirror a2) {
    if (isSubtypeQualifiers(a1, a2)) {
      return a1;
    } else if (isSubtypeQualifiers(a2, a1)) {
      return a2;
    } else {

      // Refinement by a comparison, as in `if (x == y)` or `if (a.length == n)`, takes the GLB
      // of an expression's annotation and an annotation for the values or lengths that the
      // comparison permits.  If the two are incomparable, the GLB contains the strings, lengths,
      // or values that both permit when one is @StringVal, when both are array-length or integer
      // annotations, or when one is @DoubleVal and the other is an integer annotation; otherwise,
      // the GLB is bottom.
      if (AnnotationUtils.areSameByName(a1, ValueAnnotatedTypeFactory.STRINGVAL_NAME)) {
        return glbOfStringVal(a1, a2);
      } else if (AnnotationUtils.areSameByName(a2, ValueAnnotatedTypeFactory.STRINGVAL_NAME)) {
        return glbOfStringVal(a2, a1);
      }

      AnnotationMirror arrayLengthsGlb = glbOfArrayLengths(a1, a2);
      if (arrayLengthsGlb != null) {
        return arrayLengthsGlb;
      }

      AnnotationMirror integersGlb = glbOfIntegers(a1, a2);
      if (integersGlb != null) {
        return integersGlb;
      }

      AnnotationMirror integersAndDoublesGlb = glbOfIntegersAndDoubles(a1, a2);
      if (integersAndDoublesGlb != null) {
        return integersAndDoublesGlb;
      }

      // Simply return BOTTOMVAL in other cases. Refine this if we discover use cases
      // that need a more precise GLB.
      return atypeFactory.BOTTOMVAL;
    }
  }

  @Override
  public int numberOfIterationsBeforeWidening() {
    return ValueAnnotatedTypeFactory.MAX_VALUES + 1;
  }

  @Override
  public AnnotationMirror widenedUpperBound(
      AnnotationMirror newQualifier, AnnotationMirror previousQualifier) {
    AnnotationMirror lub = leastUpperBoundQualifiers(newQualifier, previousQualifier);
    if (AnnotationUtils.areSameByName(lub, ValueAnnotatedTypeFactory.INTRANGE_NAME)) {
      Range lubRange = atypeFactory.getRange(lub);
      Range newRange = atypeFactory.getRange(newQualifier);
      Range oldRange = atypeFactory.getRange(previousQualifier);
      Range wubRange = widenedRange(newRange, oldRange, lubRange);
      return atypeFactory.createIntRangeAnnotation(wubRange);
    } else if (AnnotationUtils.areSameByName(lub, ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME)) {
      Range lubRange = atypeFactory.getRange(lub);
      Range newRange = atypeFactory.getRange(newQualifier);
      Range oldRange = atypeFactory.getRange(previousQualifier);
      Range wubRange = widenedRange(newRange, oldRange, lubRange);
      return atypeFactory.createArrayLenRangeAnnotation(wubRange);
    } else {
      return lub;
    }
  }

  /** Possible values for the bound of a widened range. */
  private static final TreeSet<Long> wideningValues = new TreeSet<>();

  static {
    for (long i :
        new long[] {
          // Wraparound for long values is deduplicated by TreeSet.
          Long.MIN_VALUE,
          Long.MAX_VALUE,
          Integer.MIN_VALUE,
          Integer.MAX_VALUE,
          Short.MIN_VALUE,
          Short.MAX_VALUE,
          Character.MIN_VALUE,
          Character.MAX_VALUE,
          Byte.MIN_VALUE,
          Byte.MAX_VALUE,
          0L
        }) {
      wideningValues.add(i - 2);
      wideningValues.add(i - 1);
      wideningValues.add(i);
      wideningValues.add(i + 1);
      wideningValues.add(i + 2);
    }
  }

  /**
   * Determines the widened range from other ranges.
   *
   * @param newRange the new range
   * @param oldRange the old range
   * @param lubRange the LUB range
   * @return the widened range
   */
  private Range widenedRange(Range newRange, Range oldRange, Range lubRange) {
    if (newRange == null || oldRange == null || lubRange.equals(oldRange)) {
      return lubRange;
    }

    long min;
    // Is the lower bound decreasing?
    if (newRange.from < oldRange.from) {
      // Non-null because wideningValues contains Long.MIN_VALUE.
      @NonNull Long floor = wideningValues.floor(newRange.from);
      min = floor;
    } else {
      min = oldRange.from;
    }

    long max;
    // Is the upper bound increasing?
    if (newRange.to > oldRange.to) {
      // Non-null because wideningValues contains Long.MAX_VALUE.
      @NonNull Long ceiling = wideningValues.ceiling(newRange.to);
      max = ceiling;
    } else {
      max = oldRange.to;
    }

    return Range.create(min, max);
  }

  /**
   * Determines the least upper bound of a1 and a2, which contains the union of their sets of
   * possible values.
   *
   * @return the least upper bound of a1 and a2
   */
  @Override
  @SuppressWarnings({
    "regex:assignment", // getMatchesRegexValues/getDoesNotMatchRegexValues return valid @Regex
    // strings
    "regex:type.arguments.not.inferred" // AnnotationUtils.getElementValueArray contains @Regex
    // strings
  })
  public @Nullable AnnotationMirror leastUpperBoundQualifiers(
      AnnotationMirror a1, AnnotationMirror a2) {
    if (!AnnotationUtils.areSameByName(getTopAnnotation(a1), getTopAnnotation(a2))) {
      // The annotations are in different hierarchies
      return null;
    }

    a1 = atypeFactory.convertSpecialIntRangeToStandardIntRange(a1);
    a2 = atypeFactory.convertSpecialIntRangeToStandardIntRange(a2);

    if (isSubtypeQualifiers(a1, a2)) {
      return a2;
    } else if (isSubtypeQualifiers(a2, a1)) {
      return a1;
    }
    String qualName1 = AnnotationUtils.annotationName(a1);
    String qualName2 = AnnotationUtils.annotationName(a2);

    if (qualName1.equals(qualName2)) {
      // If both are the same type, determine the type and merge
      switch (qualName1) {
        case ValueAnnotatedTypeFactory.INTRANGE_NAME -> {
          // special handling for IntRange
          Range intrange1 = atypeFactory.getRange(a1);
          Range intrange2 = atypeFactory.getRange(a2);
          return atypeFactory.createIntRangeAnnotation(intrange1.union(intrange2));
        }
        case ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME -> {
          // special handling for ArrayLenRange
          Range range1 = atypeFactory.getRange(a1);
          Range range2 = atypeFactory.getRange(a2);
          return atypeFactory.createArrayLenRangeAnnotation(range1.union(range2));
        }
        case ValueAnnotatedTypeFactory.INTVAL_NAME -> {
          List<Long> longs = atypeFactory.getIntValues(a1);
          CollectionsP.adjoinAll(longs, atypeFactory.getIntValues(a2));
          return atypeFactory.createIntValAnnotation(longs);
        }
        case ValueAnnotatedTypeFactory.ARRAYLEN_NAME -> {
          List<Integer> arrayLens = atypeFactory.getArrayLength(a1);
          CollectionsP.adjoinAll(arrayLens, atypeFactory.getArrayLength(a2));
          return atypeFactory.createArrayLenAnnotation(arrayLens);
        }
        case ValueAnnotatedTypeFactory.STRINGVAL_NAME -> {
          List<String> strings = atypeFactory.getStringValues(a1);
          CollectionsP.adjoinAll(strings, atypeFactory.getStringValues(a2));
          return atypeFactory.createStringAnnotation(strings);
        }
        case ValueAnnotatedTypeFactory.BOOLVAL_NAME -> {
          List<Boolean> bools = atypeFactory.getBooleanValues(a1);
          CollectionsP.adjoinAll(bools, atypeFactory.getBooleanValues(a2));
          return atypeFactory.createBooleanAnnotation(bools);
        }
        case ValueAnnotatedTypeFactory.DOUBLEVAL_NAME -> {
          List<Double> doubles = atypeFactory.getDoubleValues(a1);
          CollectionsP.adjoinAll(doubles, atypeFactory.getDoubleValues(a2));
          return atypeFactory.createDoubleAnnotation(doubles);
        }
        case ValueAnnotatedTypeFactory.MATCHES_REGEX_NAME -> {
          List<@Regex String> regexes = atypeFactory.getMatchesRegexValues(a1);
          CollectionsP.adjoinAll(regexes, atypeFactory.getMatchesRegexValues(a2));
          return atypeFactory.createMatchesRegexAnnotation(regexes);
        }
        case ValueAnnotatedTypeFactory.DOES_NOT_MATCH_REGEX_NAME -> {
          // The LUB is the intersection of the sets.
          List<@Regex String> regexes1 = atypeFactory.getDoesNotMatchRegexValues(a1);
          List<@Regex String> regexes2 = atypeFactory.getDoesNotMatchRegexValues(a2);
          regexes1.retainAll(regexes2);
          return atypeFactory.createDoesNotMatchRegexAnnotation(regexes1);
        }
        default -> throw new TypeSystemError("default case: %s %s %s%n", qualName1, a1, a2);
      }
    }

    // Special handling for dealing with the lub of two annotations that are distinct but
    // convertible (e.g. a StringVal and a MatchesRegex, or an IntVal and an IntRange).
    // Each of these variables is an annotation of the given type, or is null if neither of
    // the arguments to leastUpperBound is of the given types.
    AnnotationMirror arrayLenAnno = null;
    AnnotationMirror arrayLenRangeAnno = null;
    AnnotationMirror stringValAnno = null;
    AnnotationMirror matchesRegexAnno = null;
    AnnotationMirror doesNotMatchRegexAnno = null;
    AnnotationMirror intValAnno = null;
    AnnotationMirror intRangeAnno = null;
    AnnotationMirror doubleValAnno = null;

    switch (qualName1) {
      case ValueAnnotatedTypeFactory.ARRAYLEN_NAME -> arrayLenAnno = a1;
      case ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME -> arrayLenRangeAnno = a1;
      case ValueAnnotatedTypeFactory.STRINGVAL_NAME -> stringValAnno = a1;
      case ValueAnnotatedTypeFactory.MATCHES_REGEX_NAME -> matchesRegexAnno = a1;
      case ValueAnnotatedTypeFactory.DOES_NOT_MATCH_REGEX_NAME -> doesNotMatchRegexAnno = a1;
      case ValueAnnotatedTypeFactory.INTVAL_NAME -> intValAnno = a1;
      case ValueAnnotatedTypeFactory.INTRANGE_NAME -> intRangeAnno = a1;
      case ValueAnnotatedTypeFactory.DOUBLEVAL_NAME -> doubleValAnno = a1;
      default -> {} // Do nothing
    }

    switch (qualName2) {
      case ValueAnnotatedTypeFactory.ARRAYLEN_NAME -> arrayLenAnno = a2;
      case ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME -> arrayLenRangeAnno = a2;
      case ValueAnnotatedTypeFactory.STRINGVAL_NAME -> stringValAnno = a2;
      case ValueAnnotatedTypeFactory.MATCHES_REGEX_NAME -> matchesRegexAnno = a2;
      case ValueAnnotatedTypeFactory.DOES_NOT_MATCH_REGEX_NAME -> doesNotMatchRegexAnno = a2;
      case ValueAnnotatedTypeFactory.INTVAL_NAME -> intValAnno = a2;
      case ValueAnnotatedTypeFactory.INTRANGE_NAME -> intRangeAnno = a2;
      case ValueAnnotatedTypeFactory.DOUBLEVAL_NAME -> doubleValAnno = a2;
      default -> {} // Do nothing
    }

    // Special handling for dealing with the lub of an ArrayLenRange and an ArrayLen,
    // a StringVal with one of them, or a StringVal and a MatchesRegex.
    // Each of these converts one annotation to the other, then makes a recursive call.
    if (arrayLenAnno != null && arrayLenRangeAnno != null) {
      return leastUpperBoundQualifiers(
          arrayLenRangeAnno, atypeFactory.convertArrayLenToArrayLenRange(arrayLenAnno));
    } else if (stringValAnno != null && arrayLenAnno != null) {
      return leastUpperBoundQualifiers(
          arrayLenAnno, atypeFactory.convertStringValToArrayLen(stringValAnno));
    } else if (stringValAnno != null && arrayLenRangeAnno != null) {
      return leastUpperBoundQualifiers(
          arrayLenRangeAnno, atypeFactory.convertStringValToArrayLenRange(stringValAnno));
    } else if (stringValAnno != null && matchesRegexAnno != null) {
      return leastUpperBoundQualifiers(
          matchesRegexAnno, atypeFactory.convertStringValToMatchesRegex(stringValAnno));
    }

    if (stringValAnno != null && doesNotMatchRegexAnno != null) {
      // The lub is either doesNotMatchRegexAnno or UNKNOWNVAL.
      List<String> stringVals = atypeFactory.getStringValues(stringValAnno);
      List<@Regex String> regexes =
          AnnotationUtils.getElementValueArray(
              doesNotMatchRegexAnno, atypeFactory.doesNotMatchRegexValueElement, String.class);
      if (RegexUtil.everyStringMatchesSomeRegex(stringVals, regexes)) {
        return atypeFactory.UNKNOWNVAL;
      }
      return doesNotMatchRegexAnno;
    }

    // Annotations are both in the same hierarchy, but they are not the same.
    // If a1 and a2 are not the same type of *Value annotation, they may still be mergeable
    // because some values can be implicitly cast as others. For example, if a1 and a2 are
    // both in {DoubleVal, IntVal} then they will be converted upwards: IntVal -> DoubleVal
    // to arrive at a common annotation type.

    if (doubleValAnno != null) {
      if (intRangeAnno != null) {
        intValAnno = atypeFactory.convertIntRangeToIntVal(intRangeAnno);
        if (AnnotationUtils.areSameByName(intValAnno, ValueAnnotatedTypeFactory.UNKNOWN_NAME)) {
          intValAnno = null;
        }
      }
      if (intValAnno != null) {
        // Convert intValAnno to a @DoubleVal AnnotationMirror
        AnnotationMirror doubleValAnno2 = atypeFactory.convertIntValToDoubleVal(intValAnno);
        return leastUpperBoundQualifiers(doubleValAnno, doubleValAnno2);
      }
      return atypeFactory.UNKNOWNVAL;
    }
    if (intRangeAnno != null && intValAnno != null) {
      // Convert intValAnno to an @IntRange AnnotationMirror
      AnnotationMirror intRangeAnno2 = atypeFactory.convertIntValToIntRange(intValAnno);
      return leastUpperBoundQualifiers(intRangeAnno, intRangeAnno2);
    }

    // In all other cases, the LUB is UnknownVal.
    return atypeFactory.UNKNOWNVAL;
  }

  @Override
  public boolean isSubtypeShallow(
      AnnotationMirror subQualifier,
      TypeMirror subType,
      AnnotationMirror superQualifier,
      TypeMirror superType) {
    subQualifier = atypeFactory.convertSpecialIntRangeToStandardIntRange(subQualifier, subType);
    superQualifier =
        atypeFactory.convertSpecialIntRangeToStandardIntRange(superQualifier, superType);
    return super.isSubtypeShallow(subQualifier, subType, superQualifier, superType);
  }

  @Override
  public @Nullable AnnotationMirror leastUpperBoundShallow(
      AnnotationMirror qualifier1, TypeMirror tm1, AnnotationMirror qualifier2, TypeMirror tm2) {
    qualifier1 = atypeFactory.convertSpecialIntRangeToStandardIntRange(qualifier1, tm1);
    qualifier2 = atypeFactory.convertSpecialIntRangeToStandardIntRange(qualifier2, tm2);
    return super.leastUpperBoundShallow(qualifier1, tm1, qualifier2, tm2);
  }

  /**
   * Computes subtyping as per the subtyping in the qualifier hierarchy structure unless both
   * annotations are Value. In this case, subAnno is a subtype of superAnno iff superAnno contains
   * at least every element of subAnno.
   *
   * @return true if subAnno is a subtype of superAnno, false otherwise
   */
  @Override
  @SuppressWarnings(
      "regex:argument") // AnnotationUtils.getElementValueArray returns @Regex strings from regex
  // annotations
  public boolean isSubtypeQualifiers(AnnotationMirror subAnno, AnnotationMirror superAnno) {
    subAnno = atypeFactory.convertSpecialIntRangeToStandardIntRange(subAnno);
    superAnno = atypeFactory.convertSpecialIntRangeToStandardIntRange(superAnno);
    String subQualName = AnnotationUtils.annotationName(subAnno);
    if (subQualName.equals(ValueAnnotatedTypeFactory.UNKNOWN_NAME)) {
      superAnno = atypeFactory.convertToUnknown(superAnno);
    }
    String superQualName = AnnotationUtils.annotationName(superAnno);
    if (superQualName.equals(ValueAnnotatedTypeFactory.UNKNOWN_NAME)
        || subQualName.equals(ValueAnnotatedTypeFactory.BOTTOMVAL_NAME)) {
      return true;
    } else if (superQualName.equals(ValueAnnotatedTypeFactory.BOTTOMVAL_NAME)
        || subQualName.equals(ValueAnnotatedTypeFactory.UNKNOWN_NAME)) {
      return false;
    } else if (superQualName.equals(ValueAnnotatedTypeFactory.POLY_NAME)) {
      return subQualName.equals(ValueAnnotatedTypeFactory.POLY_NAME);
    } else if (subQualName.equals(ValueAnnotatedTypeFactory.POLY_NAME)) {
      return false;
    } else if (superQualName.equals(subQualName)) {
      // Same annotation name, so might be subtype
      if (subQualName.equals(ValueAnnotatedTypeFactory.INTRANGE_NAME)
          || subQualName.equals(ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME)) {
        // Special case for range-based annotations
        Range superRange = atypeFactory.getRange(superAnno);
        Range subRange = atypeFactory.getRange(subAnno);
        return superRange.contains(subRange);
      } else if (subQualName.equals(ValueAnnotatedTypeFactory.DOES_NOT_MATCH_REGEX_NAME)) {
        List<String> superValues =
            AnnotationUtils.getElementValueArray(
                superAnno, atypeFactory.doesNotMatchRegexValueElement, String.class);
        List<String> subValues =
            AnnotationUtils.getElementValueArray(
                subAnno, atypeFactory.doesNotMatchRegexValueElement, String.class);
        return subValues.containsAll(superValues);
      } else {
        // The annotations have the same name, which is one of:
        // ArrayLen, BoolVal, DoubleVal, EnumVal, StringVal, MatchesRegex.
        @SuppressWarnings("deprecation") // concrete annotation class is not known
        List<Object> superValues =
            AnnotationUtils.getElementValueArray(superAnno, "value", Object.class, false);
        @SuppressWarnings("deprecation") // concrete annotation class is not known
        List<Object> subValues =
            AnnotationUtils.getElementValueArray(subAnno, "value", Object.class, false);
        return superValues.containsAll(subValues);
      }
    }
    switch (subQualName + superQualName) {
      case ValueAnnotatedTypeFactory.INTVAL_NAME + ValueAnnotatedTypeFactory.DOUBLEVAL_NAME -> {
        List<Double> superValues = atypeFactory.getDoubleValues(superAnno);
        List<Double> subValues =
            atypeFactory.convertLongListToDoubleList(atypeFactory.getIntValues(subAnno));
        return superValues.containsAll(subValues);
      }
      case ValueAnnotatedTypeFactory.INTVAL_NAME + ValueAnnotatedTypeFactory.INTRANGE_NAME,
          ValueAnnotatedTypeFactory.ARRAYLEN_NAME
              + ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME -> {
        Range superRange = atypeFactory.getRange(superAnno);
        List<Long> subLongValues = atypeFactory.getArrayLenOrIntValue(subAnno);
        Range subLongRange = Range.create(subLongValues);
        return superRange.contains(subLongRange);
      }
      case ValueAnnotatedTypeFactory.INTRANGE_NAME + ValueAnnotatedTypeFactory.DOUBLEVAL_NAME -> {
        // The range is a subtype if the conversion to `double` of each integer in it is one of the
        // values of `superAnno`.  A range that is too wide to enumerate can satisfy that, because
        // converting an integer beyond 2^53 to `double` rounds it:  each `long` from 2^62 - 256
        // to 2^62 + 512 converts to 2^62.  Conversion is monotonic, and each integral `double` in
        // the range of `long` (or 2^63, the conversion of `Long.MAX_VALUE`) is the conversion of
        // an integer, so the conversions of the integers in the range are the integral `double`s
        // from the conversion of its lower bound to the conversion of its upper bound.
        Range subRange = atypeFactory.getRange(subAnno);
        if (subRange.isNothing()) {
          return true;
        }
        List<Double> superDoubleValues = atypeFactory.getDoubleValues(superAnno);
        double last = (double) subRange.to;
        // Each iteration that does not return visits a distinct value of `superDoubleValues`, so
        // the loop terminates after at most `superDoubleValues.size() + 1` iterations.
        for (double d = (double) subRange.from;
            d <= last;
            d = Math.abs(d) < 0x1p53 ? d + 1 : Math.nextUp(d)) {
          if (!superDoubleValues.contains(d)) {
            return false;
          }
        }
        return true;
      }
      case ValueAnnotatedTypeFactory.INTRANGE_NAME + ValueAnnotatedTypeFactory.INTVAL_NAME,
          ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME
              + ValueAnnotatedTypeFactory.ARRAYLEN_NAME -> {
        Range subRange2 = atypeFactory.getRange(subAnno);
        if (subRange2.isWiderThan(ValueAnnotatedTypeFactory.MAX_VALUES)) {
          return false;
        }
        List<Long> superValues2 = atypeFactory.getArrayLenOrIntValue(superAnno);
        List<Long> subValues2 = ValueCheckerUtils.getValuesFromRange(subRange2, Long.class);
        return superValues2.containsAll(subValues2);
      }
      case ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME + ValueAnnotatedTypeFactory.STRINGVAL_NAME,
          ValueAnnotatedTypeFactory.ARRAYLEN_NAME + ValueAnnotatedTypeFactory.STRINGVAL_NAME -> {
        // Allow @ArrayLen(0) to be converted to @StringVal("")
        List<String> superStringValues = atypeFactory.getStringValues(superAnno);
        return superStringValues.contains("") && atypeFactory.getMaxLenValue(subAnno) == 0;
      }
      case ValueAnnotatedTypeFactory.STRINGVAL_NAME
              + ValueAnnotatedTypeFactory.MATCHES_REGEX_NAME -> {
        List<String> strings = atypeFactory.getStringValues(subAnno);
        List<String> regexes =
            AnnotationUtils.getElementValueArray(
                superAnno, atypeFactory.matchesRegexValueElement, String.class);
        return RegexUtil.everyStringMatchesSomeRegex(strings, regexes);
      }
      case ValueAnnotatedTypeFactory.STRINGVAL_NAME
              + ValueAnnotatedTypeFactory.DOES_NOT_MATCH_REGEX_NAME -> {
        List<String> strings = atypeFactory.getStringValues(subAnno);
        List<String> regexes =
            AnnotationUtils.getElementValueArray(
                superAnno, atypeFactory.doesNotMatchRegexValueElement, String.class);
        return RegexUtil.noStringMatchesAnyRegex(strings, regexes);
      }
      case ValueAnnotatedTypeFactory.STRINGVAL_NAME + ValueAnnotatedTypeFactory.ARRAYLEN_NAME -> {
        // StringVal is a subtype of ArrayLen, if all the strings have one of the correct
        // lengths.
        List<Integer> superIntValues = atypeFactory.getArrayLength(superAnno);
        List<String> subStringValues = atypeFactory.getStringValues(subAnno);
        for (String value : subStringValues) {
          if (!superIntValues.contains(value.length())) {
            return false;
          }
        }
        return true;
      }
      case ValueAnnotatedTypeFactory.STRINGVAL_NAME
              + ValueAnnotatedTypeFactory.ARRAYLENRANGE_NAME -> {
        // StringVal is a subtype of ArrayLenRange, if all the strings have a length in the
        // range.
        Range superRange2 = atypeFactory.getRange(superAnno);
        List<String> subValues3 = atypeFactory.getStringValues(subAnno);
        for (String value : subValues3) {
          if (!superRange2.contains(value.length())) {
            return false;
          }
        }
        return true;
      }
      default -> {
        return false;
      }
    }
  }
}
