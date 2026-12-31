package org.checkerframework.checker.index.upperbound;

import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.util.TreePath;
import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.Elements;
import org.checkerframework.checker.index.BaseAnnotatedTypeFactoryForIndexChecker;
import org.checkerframework.checker.index.IndexChecker;
import org.checkerframework.checker.index.IndexMethodIdentifier;
import org.checkerframework.checker.index.IndexUtil;
import org.checkerframework.checker.index.OffsetDependentTypesHelper;
import org.checkerframework.checker.index.inequality.LessThanAnnotatedTypeFactory;
import org.checkerframework.checker.index.inequality.LessThanChecker;
import org.checkerframework.checker.index.lowerbound.LowerBoundAnnotatedTypeFactory;
import org.checkerframework.checker.index.lowerbound.LowerBoundChecker;
import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.IndexOrHigh;
import org.checkerframework.checker.index.qual.IndexOrLow;
import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.LTOMLengthOf;
import org.checkerframework.checker.index.qual.LengthOf;
import org.checkerframework.checker.index.qual.NegativeIndexFor;
import org.checkerframework.checker.index.qual.PolyIndex;
import org.checkerframework.checker.index.qual.PolyUpperBound;
import org.checkerframework.checker.index.qual.SameLen;
import org.checkerframework.checker.index.qual.SearchIndexFor;
import org.checkerframework.checker.index.qual.UpperBoundBottom;
import org.checkerframework.checker.index.qual.UpperBoundLiteral;
import org.checkerframework.checker.index.qual.UpperBoundUnknown;
import org.checkerframework.checker.index.samelen.SameLenAnnotatedTypeFactory;
import org.checkerframework.checker.index.samelen.SameLenChecker;
import org.checkerframework.checker.index.searchindex.SearchIndexAnnotatedTypeFactory;
import org.checkerframework.checker.index.searchindex.SearchIndexChecker;
import org.checkerframework.checker.index.substringindex.SubstringIndexAnnotatedTypeFactory;
import org.checkerframework.checker.index.substringindex.SubstringIndexChecker;
import org.checkerframework.checker.index.upperbound.UBQualifier.LessThanLengthOf;
import org.checkerframework.checker.index.upperbound.UBQualifier.UpperBoundLiteralQualifier;
import org.checkerframework.checker.index.upperbound.UBQualifier.UpperBoundUnknownQualifier;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.value.ValueAnnotatedTypeFactory;
import org.checkerframework.common.value.ValueChecker;
import org.checkerframework.common.value.ValueCheckerUtils;
import org.checkerframework.common.value.qual.BottomVal;
import org.checkerframework.common.value.util.Range;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.ElementQualifierHierarchy;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory.JavaExpressionAndOffset;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.treeannotator.ListTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.framework.type.typeannotator.ListTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.TypeAnnotator;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeKindUtils;
import org.checkerframework.javacutil.TypeSystemError;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Implements the introduction rules for the Upper Bound Checker.
 *
 * <p>Rules implemented by this class:
 *
 * <ul>
 *   <li>1. Math.min has unusual semantics that combines annotations for the UBC. The result of
 *       Math.min of two literals is the smaller literal, unless converting a literal to the type of
 *       the parameters of the selected Math.min overload changes its value, in which case the
 *       result is unknown. The result of Math.min of a literal and a non-literal has the
 *       non-literal's type. Otherwise, the result is the combination of the arguments' types, as
 *       {@link UBQualifier#combineFacts} computes it. The type of a non-literal argument that the
 *       conversion might round, as the {@code float} overload rounds an {@code int}, is treated as
 *       unknown.
 *   <li>2. The return type of Random.nextInt depends on the argument, but is not equal to it, so a
 *       polymorphic qualifier is insufficient.
 *   <li>3. Unary negation on a NegativeIndexFor (from the SearchIndex Checker) results in a
 *       LTLengthOf for the same arrays.
 *   <li>4. Right shifting a non-negative expression by a constant between 0 and 30 preserves the
 *       type of the left side expression, except that a literal left side yields the literal of the
 *       shifted value, as {@code 8 >> 1} yields {@code @UpperBoundLiteral(4)}. Right shifting a
 *       literal by an amount that is not a constant between 0 and 30 yields unknown.
 *   <li>5. If either argument to a bitwise and expression is non-negative, the and expression
 *       retains that argument's upper bound type, unless that type is a literal. If both are
 *       non-negative, the result of the expression is the combination of the two, as {@link
 *       UBQualifier#combineFacts} computes it, except that two literals yield the literal of their
 *       bitwise and, and a literal and a non-literal yield the non-literal's type.
 *   <li>6. if numerator &ge; 0, then numerator % divisor &le; numerator, so the result retains the
 *       numerator's upper bound type, unless that type is a literal. If both arguments are
 *       non-negative literals, the divisor is non-zero, and converting both arguments to the
 *       promoted type of the remainder expression (JLS 5.6) preserves their values, the result is
 *       the literal of their remainder.
 *   <li>7. if divisor &ge; 0, then numerator % divisor &lt; divisor
 *   <li>8. If the numerator is an array length access of an array with non-zero length, and the
 *       divisor is greater than one, glb the result with an LTL of the array.
 *   <li>9. if numeratorTree is a + b and divisor is greater than 1, and a and b are less than the
 *       length of some sequence, then (a + b) / divisor is less than the length of that sequence.
 *   <li>10. Special handling for Math.random: Math.random() * array.length is LTL array.
 * </ul>
 */
public class UpperBoundAnnotatedTypeFactory extends BaseAnnotatedTypeFactoryForIndexChecker {

  /** The @{@link UpperBoundUnknown} annotation. */
  public final AnnotationMirror UNKNOWN =
      AnnotationBuilder.fromClass(elements, UpperBoundUnknown.class);

  /** The @{@link UpperBoundBottom} annotation. */
  public final AnnotationMirror BOTTOM =
      AnnotationBuilder.fromClass(elements, UpperBoundBottom.class);

  /** The @{@link PolyUpperBound} annotation. */
  public final AnnotationMirror POLY = AnnotationBuilder.fromClass(elements, PolyUpperBound.class);

  /** The @{@link UpperBoundLiteral}(-1) annotation. */
  @SuppressWarnings("this-escape")
  public final AnnotationMirror NEGATIVEONE =
      new AnnotationBuilder(getProcessingEnv(), UpperBoundLiteral.class)
          .setValue("value", -1)
          .build();

  /** The @{@link UpperBoundLiteral}(0) annotation. */
  @SuppressWarnings("this-escape")
  public final AnnotationMirror ZERO =
      new AnnotationBuilder(getProcessingEnv(), UpperBoundLiteral.class)
          .setValue("value", 0)
          .build();

  /** The @{@link UpperBoundLiteral}(1) annotation. */
  @SuppressWarnings("this-escape")
  public final AnnotationMirror ONE =
      new AnnotationBuilder(getProcessingEnv(), UpperBoundLiteral.class)
          .setValue("value", 1)
          .build();

  /** The NegativeIndexFor.value element/field. */
  public final ExecutableElement negativeIndexForValueElement =
      TreeUtils.getMethod(NegativeIndexFor.class, "value", 0, processingEnv);

  /** The SameLen.value element/field. */
  public final ExecutableElement sameLenValueElement =
      TreeUtils.getMethod(SameLen.class, "value", 0, processingEnv);

  /** The LTLengthOf.value element/field. */
  public final ExecutableElement ltLengthOfValueElement =
      TreeUtils.getMethod(LTLengthOf.class, "value", 0, processingEnv);

  /** The LTLengthOf.offset element/field. */
  public final ExecutableElement ltLengthOfOffsetElement =
      TreeUtils.getMethod(LTLengthOf.class, "offset", 0, processingEnv);

  /** The LTEqLengthOf.value element/field. */
  public final ExecutableElement ltEqLengthOfValueElement =
      TreeUtils.getMethod(LTEqLengthOf.class, "value", 0, processingEnv);

  /** The LTOMLengthOf.value element/field. */
  public final ExecutableElement ltOMLengthOfValueElement =
      TreeUtils.getMethod(LTOMLengthOf.class, "value", 0, processingEnv);

  /** Predicates about what method an invocation is calling. */
  private final IndexMethodIdentifier imf;

  /** Create a new UpperBoundAnnotatedTypeFactory. */
  @SuppressWarnings("this-escape")
  public UpperBoundAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);

    addAliasedTypeAnnotation(IndexFor.class, LTLengthOf.class, true);
    addAliasedTypeAnnotation(IndexOrLow.class, LTLengthOf.class, true);
    addAliasedTypeAnnotation(IndexOrHigh.class, LTEqLengthOf.class, true);
    addAliasedTypeAnnotation(SearchIndexFor.class, LTLengthOf.class, true);
    addAliasedTypeAnnotation(NegativeIndexFor.class, LTLengthOf.class, true);
    addAliasedTypeAnnotation(LengthOf.class, LTEqLengthOf.class, true);
    addAliasedTypeAnnotation(PolyIndex.class, POLY);

    imf = new IndexMethodIdentifier(this);

    this.postInit();
  }

  /** Gets a helper object that holds references to methods with special handling. */
  IndexMethodIdentifier getMethodIdentifier() {
    return imf;
  }

  @Override
  protected Set<Class<? extends Annotation>> createSupportedTypeQualifiers() {
    // Because the Index Checker is a subclass, the qualifiers have to be explicitly defined.
    return new LinkedHashSet<>(
        Arrays.asList(
            UpperBoundUnknown.class,
            LTEqLengthOf.class,
            LTLengthOf.class,
            LTOMLengthOf.class,
            UpperBoundLiteral.class,
            UpperBoundBottom.class,
            PolyUpperBound.class));
  }

  /**
   * Provides a way to query the Constant Value Checker, which computes the values of expressions
   * known at compile time (constant propagation and folding).
   */
  ValueAnnotatedTypeFactory getValueAnnotatedTypeFactory() {
    return getTypeFactoryOfSubchecker(ValueChecker.class);
  }

  /**
   * Provides a way to query the Search Index Checker, which helps the Index Checker type the
   * results of calling the JDK's binary search methods correctly.
   */
  private SearchIndexAnnotatedTypeFactory getSearchIndexAnnotatedTypeFactory() {
    return getTypeFactoryOfSubchecker(SearchIndexChecker.class);
  }

  /**
   * Gets the annotated type factory of the Substring Index Checker running along with the Upper
   * Bound Checker, allowing it to refine the upper bounds of expressions annotated by Substring
   * Index Checker annotations.
   */
  SubstringIndexAnnotatedTypeFactory getSubstringIndexAnnotatedTypeFactory() {
    return getTypeFactoryOfSubchecker(SubstringIndexChecker.class);
  }

  /**
   * Provides a way to query the SameLen (same length) Checker, which determines the relationships
   * among the lengths of arrays.
   */
  SameLenAnnotatedTypeFactory getSameLenAnnotatedTypeFactory() {
    return getTypeFactoryOfSubchecker(SameLenChecker.class);
  }

  /**
   * Provides a way to query the Lower Bound Checker, which determines whether each integer in the
   * program is non-negative or not, and checks that no possibly negative integers are used to
   * access arrays.
   */
  LowerBoundAnnotatedTypeFactory getLowerBoundAnnotatedTypeFactory() {
    return getTypeFactoryOfSubchecker(LowerBoundChecker.class);
  }

  /** Returns the LessThan Checker's annotated type factory. */
  public LessThanAnnotatedTypeFactory getLessThanAnnotatedTypeFactory() {
    return getTypeFactoryOfSubchecker(LessThanChecker.class);
  }

  @Override
  public void addComputedTypeAnnotations(Element element, AnnotatedTypeMirror type) {
    super.addComputedTypeAnnotations(element, type);
    if (element != null && !ajavaTypes.isParsing()) {
      AnnotatedTypeMirror valueType = getValueAnnotatedTypeFactory().getAnnotatedType(element);
      addUpperBoundTypeFromValueType(valueType, type);
    }
  }

  @Override
  public void addComputedTypeAnnotations(Tree tree, AnnotatedTypeMirror type, boolean iUseFlow) {
    super.addComputedTypeAnnotations(tree, type, iUseFlow);
    // If dataflow shouldn't be used to compute this type, then do not use the result from
    // the Value Checker, because dataflow is used to compute that type.  (Without this,
    // "int i = 1; --i;" fails.)
    if (iUseFlow && tree != null && !ajavaTypes.isParsing() && TreeUtils.isExpressionTree(tree)) {
      AnnotatedTypeMirror valueType = getValueAnnotatedTypeFactory().getAnnotatedType(tree);
      addUpperBoundTypeFromValueType(valueType, type);
    }
  }

  /**
   * Checks if valueType contains a {@link org.checkerframework.common.value.qual.BottomVal}
   * annotation. If so, adds an {@link UpperBoundBottom} annotation to type.
   *
   * @param valueType annotated type from the {@link ValueAnnotatedTypeFactory}
   * @param type annotated type from this factory that is side-effected
   */
  private void addUpperBoundTypeFromValueType(
      AnnotatedTypeMirror valueType, AnnotatedTypeMirror type) {
    if (containsSameByClass(valueType.getPrimaryAnnotations(), BottomVal.class)) {
      type.replaceAnnotation(BOTTOM);
    }
  }

  @Override
  protected CFAnalysis createFlowAnalysis() {
    return new UpperBoundAnalysis(checker, this);
  }

  @Override
  protected TypeAnnotator createTypeAnnotator() {
    return new ListTypeAnnotator(new UpperBoundTypeAnnotator(this), super.createTypeAnnotator());
  }

  /**
   * Performs pre-processing on annotations written by users, replacing illegal annotations by legal
   * ones.
   */
  private final class UpperBoundTypeAnnotator extends TypeAnnotator {

    /**
     * Creates an UpperBoundTypeAnnotator.
     *
     * @param atypeFactory the annotated type factory
     */
    private UpperBoundTypeAnnotator(AnnotatedTypeFactory atypeFactory) {
      super(atypeFactory);
    }

    @Override
    protected Void scan(AnnotatedTypeMirror type, Void aVoid) {
      // If there is an LTLengthOf annotation whose argument lengths don't match, replace it
      // with bottom.  (A warning is issued in UpperBoundVisitor#visitAnnotation.)
      AnnotationMirror anm = type.getPrimaryAnnotation(LTLengthOf.class);
      if (anm != null) {
        List<String> sequences =
            AnnotationUtils.getElementValueArray(anm, ltLengthOfValueElement, String.class);
        List<String> offsets =
            AnnotationUtils.getElementValueArray(
                anm, ltLengthOfOffsetElement, String.class, Collections.emptyList());
        if (sequences != null
            && offsets != null
            && sequences.size() != offsets.size()
            && !offsets.isEmpty()) {
          // Cannot use type.replaceAnnotation because it will call isSubtype, which will
          // try to process the annotation and throw an error.
          type.clearPrimaryAnnotations();
          type.addAnnotation(BOTTOM);
        }
      }
      return super.scan(type, aVoid);
    }
  }

  @Override
  protected DependentTypesHelper createDependentTypesHelper() {
    return new OffsetDependentTypesHelper(this);
  }

  /**
   * Queries the SameLen Checker to return the type that the SameLen Checker associates with the
   * given tree.
   */
  public @Nullable AnnotationMirror sameLenAnnotationFromTree(Tree tree) {
    AnnotatedTypeMirror sameLenType = getSameLenAnnotatedTypeFactory().getAnnotatedType(tree);
    return sameLenType.getPrimaryAnnotation(SameLen.class);
  }

  // Wrapper methods for accessing the IndexMethodIdentifier.

  public boolean isMathMin(Tree methodTree) {
    return imf.isMathMin(methodTree);
  }

  /**
   * Returns true if the tree is for {@code Random.nextInt(int)}.
   *
   * @param methodTree a tree to check
   * @return true iff the tree is for {@code Random.nextInt(int)}
   */
  public boolean isRandomNextInt(Tree methodTree) {
    return imf.isRandomNextInt(methodTree, processingEnv);
  }

  /**
   * Creates a new @LTLengthOf annotation.
   *
   * @param names the arguments to @LTLengthOf
   * @return a new @LTLengthOf annotation with the given arguments
   */
  AnnotationMirror createLTLengthOfAnnotation(String... names) {
    if (names == null || names.length == 0) {
      throw new TypeSystemError(
          "createLTLengthOfAnnotation: bad argument %s", Arrays.toString(names));
    }
    AnnotationBuilder builder = new AnnotationBuilder(getProcessingEnv(), LTLengthOf.class);
    builder.setValue("value", names);
    return builder.build();
  }

  /**
   * Creates a new @LTEqLengthOf annotation.
   *
   * @param names the arguments to @LTEqLengthOf
   * @return a new @LTEqLengthOf annotation with the given arguments
   */
  AnnotationMirror createLTEqLengthOfAnnotation(String... names) {
    if (names == null || names.length == 0) {
      throw new TypeSystemError(
          "createLTEqLengthOfAnnotation: bad argument %s", Arrays.toString(names));
    }
    AnnotationBuilder builder = new AnnotationBuilder(getProcessingEnv(), LTEqLengthOf.class);
    builder.setValue("value", names);
    return builder.build();
  }

  /**
   * Returns true iff the given node has the passed Lower Bound qualifier according to the LBC. The
   * last argument should be Positive.class, NonNegative.class, or GTENegativeOne.class.
   *
   * @param node the given node
   * @param classOfType one of Positive.class, NonNegative.class, or GTENegativeOne.class
   * @return true iff the given node has the passed Lower Bound qualifier according to the LBC
   */
  public boolean hasLowerBoundTypeByClass(Node node, Class<? extends Annotation> classOfType) {
    Tree tree = node.getTree();
    if (tree == null) {
      return false;
    }
    LowerBoundAnnotatedTypeFactory lowerBoundATF = getLowerBoundAnnotatedTypeFactory();
    return areSameByClass(
        lowerBoundATF.getAnnotationInHierarchyNonNull(
            lowerBoundATF.getAnnotatedType(tree), lowerBoundATF.UNKNOWN),
        classOfType);
  }

  @Override
  protected QualifierHierarchy createQualifierHierarchy() {
    return new UpperBoundQualifierHierarchy(this.getSupportedTypeQualifiers(), elements);
  }

  /** The qualifier hierarchy for the upper bound type system. */
  protected final class UpperBoundQualifierHierarchy extends ElementQualifierHierarchy {
    /**
     * Creates an UpperBoundQualifierHierarchy from the given classes.
     *
     * @param qualifierClasses classes of annotations that are the qualifiers
     * @param elements element utils
     */
    UpperBoundQualifierHierarchy(
        Collection<Class<? extends Annotation>> qualifierClasses, Elements elements) {
      super(qualifierClasses, elements, UpperBoundAnnotatedTypeFactory.this);
    }

    @Override
    public AnnotationMirror greatestLowerBoundQualifiers(AnnotationMirror a1, AnnotationMirror a2) {
      UBQualifier a1Obj = UBQualifier.createUBQualifier(a1, (IndexChecker) checker);
      UBQualifier a2Obj = UBQualifier.createUBQualifier(a2, (IndexChecker) checker);
      UBQualifier glb = a1Obj.glb(a2Obj);
      return convertUBQualifierToAnnotation(glb);
    }

    /**
     * {@inheritDoc}
     *
     * <p>This implementation returns the qualifier that {@link UBQualifier#combineFacts} computes.
     * For example, for {@code @UpperBoundLiteral(3)} and {@code @LTLengthOf("a")}, it returns
     * {@code @LTLengthOf("a")}. The result does not depend on which argument is preferred.
     */
    @Override
    public AnnotationMirror combineFacts(
        AnnotationMirror preferredQualifier, AnnotationMirror otherQualifier) {
      UBQualifier preferredObj =
          UBQualifier.createUBQualifier(preferredQualifier, (IndexChecker) checker);
      UBQualifier otherObj = UBQualifier.createUBQualifier(otherQualifier, (IndexChecker) checker);
      return convertUBQualifierToAnnotation(preferredObj.combineFacts(otherObj));
    }

    /**
     * Determines the least upper bound of a1 and a2. If a1 and a2 are both the same type of Value
     * annotation, then the LUB is the result of taking the intersection of values from both a1 and
     * a2.
     *
     * @return the least upper bound of a1 and a2
     */
    @Override
    public AnnotationMirror leastUpperBoundQualifiers(AnnotationMirror a1, AnnotationMirror a2) {
      UBQualifier a1Obj = UBQualifier.createUBQualifier(a1, (IndexChecker) checker);
      UBQualifier a2Obj = UBQualifier.createUBQualifier(a2, (IndexChecker) checker);
      UBQualifier lub = a1Obj.lub(a2Obj);
      return convertUBQualifierToAnnotation(lub);
    }

    @Override
    public AnnotationMirror widenedUpperBound(
        AnnotationMirror newQualifier, AnnotationMirror previousQualifier) {
      UBQualifier a1Obj = UBQualifier.createUBQualifier(newQualifier, (IndexChecker) checker);
      UBQualifier a2Obj = UBQualifier.createUBQualifier(previousQualifier, (IndexChecker) checker);
      UBQualifier lub = a1Obj.widenUpperBound(a2Obj);
      return convertUBQualifierToAnnotation(lub);
    }

    @Override
    public int numberOfIterationsBeforeWidening() {
      return 10;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Computes subtyping as per the subtyping in the qualifier hierarchy structure unless both
     * annotations have the same class. In this case, rhs is a subtype of lhs iff rhs contains every
     * element of lhs.
     */
    @Override
    public boolean isSubtypeQualifiers(AnnotationMirror subAnno, AnnotationMirror superAnno) {
      UBQualifier subtypeQual = UBQualifier.createUBQualifier(subAnno, (IndexChecker) checker);
      UBQualifier supertypeQual = UBQualifier.createUBQualifier(superAnno, (IndexChecker) checker);
      return subtypeQual.isSubtype(supertypeQual);
    }
  }

  @Override
  public TreeAnnotator createTreeAnnotator() {
    return new ListTreeAnnotator(new UpperBoundTreeAnnotator(this), super.createTreeAnnotator());
  }

  protected class UpperBoundTreeAnnotator extends TreeAnnotator {

    public UpperBoundTreeAnnotator(UpperBoundAnnotatedTypeFactory factory) {
      super(factory);
    }

    /**
     * This exists for Math.min and Random.nextInt, which must be special-cased.
     *
     * <ul>
     *   <li>Math.min has unusual semantics that combines annotations for the UBC.
     *   <li>The return type of Random.nextInt depends on the argument, but is not equal to it, so a
     *       polymorphic qualifier is insufficient.
     * </ul>
     *
     * Other methods should not be special-cased here unless there is a compelling reason to do so.
     */
    @Override
    public Void visitMethodInvocation(MethodInvocationTree tree, AnnotatedTypeMirror type) {
      if (isMathMin(tree)) {
        AnnotatedTypeMirror leftType = getAnnotatedType(tree.getArguments().get(0));
        AnnotatedTypeMirror rightType = getAnnotatedType(tree.getArguments().get(1));
        AnnotationMirror leftAnno = getAnnotationInHierarchyNonNull(leftType, UNKNOWN);
        AnnotationMirror rightAnno = getAnnotationInHierarchyNonNull(rightType, UNKNOWN);
        UBQualifier leftQual = UBQualifier.createUBQualifier(leftAnno, (IndexChecker) checker);
        UBQualifier rightQual = UBQualifier.createUBQualifier(rightAnno, (IndexChecker) checker);
        // Method invocation conversion to the selected overload's parameter type might change
        // the arguments' values (e.g., int to float).
        TypeKind paramKind = promotedNumericKind(type.getUnderlyingType(), null);
        // Rounding might make a non-literal argument greater than its bound allows.  If `n` is
        // 67108870 and has type @LTLengthOf("a"), and `a.length` is 67108871, then `Math.min(n,
        // 67108872.0f)` is 67108872.0f.  A literal argument is handled below.
        if (!leftQual.isLiteral() && conversionMightRound(tree.getArguments().get(0), paramKind)) {
          leftAnno = UNKNOWN;
          leftQual = UpperBoundUnknownQualifier.UNKNOWN;
        }
        if (!rightQual.isLiteral() && conversionMightRound(tree.getArguments().get(1), paramKind)) {
          rightAnno = UNKNOWN;
          rightQual = UpperBoundUnknownQualifier.UNKNOWN;
        }
        if (leftQual.isLiteral() && rightQual.isLiteral()) {
          int leftValue = ((UpperBoundLiteralQualifier) leftQual).getValue();
          int rightValue = ((UpperBoundLiteralQualifier) rightQual).getValue();
          // If conversion changes a literal's value, then the result is not exact.
          if (convertsExactly(leftValue, paramKind) && convertsExactly(rightValue, paramKind)) {
            type.replaceAnnotation(leftValue <= rightValue ? leftAnno : rightAnno);
          } else {
            type.replaceAnnotation(UNKNOWN);
          }
        } else if (leftQual.isLiteral()) {
          // The result is at most the literal's value, but it might differ from it, so the
          // result's type must not be a literal, which denotes an exact value.
          type.replaceAnnotation(rightAnno);
        } else if (rightQual.isLiteral()) {
          type.replaceAnnotation(leftAnno);
        } else {
          type.replaceAnnotation(convertUBQualifierToAnnotation(leftQual.combineFacts(rightQual)));
        }
      }
      if (isRandomNextInt(tree)) {
        AnnotatedTypeMirror argType = getAnnotatedType(tree.getArguments().get(0));
        AnnotationMirror anno = getAnnotationInHierarchyNonNull(argType, UNKNOWN);
        UBQualifier qualifier = UBQualifier.createUBQualifier(anno, (IndexChecker) checker);
        qualifier = qualifier.plusOffset(1);
        type.replaceAnnotation(convertUBQualifierToAnnotation(qualifier));
      }
      if (imf.isIndexOfString(tree)) {
        // String#indexOf(String) and its variants that also take a String technically
        // return (and are annotated as) @LTEqLengthOf the receiver. However, the result is
        // always @LTLengthOf the receiver unless both the receiver and the target string
        // are the empty string: "".indexOf("") returns 0, which isn't an index into "". So,
        // this special case modifies the return type of these methods if either the
        // parameter or the receiver is known (by the Value Checker) to not be the empty
        // string. There are three ways the Value Checker might have that information:
        // either string could have a @StringVal annotation whose value doesn't include "",
        // either could have an @ArrayLen annotation whose value doesn't contain zero, or
        // either could have an @ArrayLenRange annotation whose from value is any positive
        // integer.
        ValueAnnotatedTypeFactory vatf =
            ((UpperBoundAnnotatedTypeFactory) this.atypeFactory).getValueAnnotatedTypeFactory();
        AnnotatedTypeMirror argType = vatf.getAnnotatedType(tree.getArguments().get(0));
        AnnotatedTypeMirror receiverType = vatf.getReceiverType(tree);
        if (definitelyIsNotTheEmptyString(argType, vatf)
            || definitelyIsNotTheEmptyString(receiverType, vatf)) {
          String receiverName = JavaExpression.getReceiver(tree).toString();
          UBQualifier ltLengthOfReceiver = UBQualifier.createUBQualifier(receiverName, "0");
          UBQualifier currentUBQualifier =
              UBQualifier.createUBQualifier(type, UNKNOWN, (IndexChecker) checker);
          UBQualifier result = currentUBQualifier.combineFacts(ltLengthOfReceiver);
          type.replaceAnnotation(convertUBQualifierToAnnotation(result));
        }
      }
      return super.visitMethodInvocation(tree, type);
    }

    /**
     * Returns true if the given Value Checker annotations guarantee that the annotated element is
     * not the empty string.
     *
     * @param atm an annotated type from the Value Checker
     * @param vatf the Value Annotated Type Factory
     * @return true iff atm contains a {@code StringVal} annotation whose value doesn't contain "",
     *     an {@code ArrayLen} annotation whose value doesn't contain 0, or an {@code ArrayLenRange}
     *     annotation whose from value is greater than 0
     */
    private boolean definitelyIsNotTheEmptyString(
        AnnotatedTypeMirror atm, ValueAnnotatedTypeFactory vatf) {
      AnnotationMirrorSet annos = atm.getPrimaryAnnotations();
      for (AnnotationMirror anno : annos) {
        switch (AnnotationUtils.annotationName(anno)) {
          case ValueAnnotatedTypeFactory.STRINGVAL_NAME -> {
            List<String> strings = vatf.getStringValues(anno);
            if (strings != null && !strings.contains("")) {
              return true;
            }
          }
          case ValueAnnotatedTypeFactory.ARRAYLEN_NAME -> {
            List<Integer> lengths = vatf.getArrayLength(anno);
            if (lengths != null && !lengths.contains(0)) {
              return true;
            }
          }
          default -> {
            Range range = vatf.getRange(anno);
            if (range != null && range.from > 0) {
              return true;
            }
          }
        }
      }
      return false;
    }

    @Override
    public Void visitLiteral(LiteralTree tree, AnnotatedTypeMirror type) {
      // Could also handle long literals, but array indexes are always ints.
      if (tree.getKind() == Tree.Kind.INT_LITERAL) {
        type.addAnnotation(createLiteral(((Integer) tree.getValue()).intValue()));
      }
      return super.visitLiteral(tree, type);
    }

    /* Handles case 3. */
    @Override
    public Void visitUnary(UnaryTree tree, AnnotatedTypeMirror type) {
      // Dataflow refines this type if possible
      if (tree.getKind() == Tree.Kind.BITWISE_COMPLEMENT) {
        addAnnotationForBitwiseComplement(
            getSearchIndexAnnotatedTypeFactory().getAnnotatedType(tree.getExpression()), type);
      } else if (tree.getKind() == Tree.Kind.POSTFIX_INCREMENT
          || tree.getKind() == Tree.Kind.POSTFIX_DECREMENT) {
        // The value of a postfix increment or decrement is the operand's value, so the result has
        // the operand's type.
        atypeFactory.replaceAnnotations(atypeFactory.getAnnotatedType(tree.getExpression()), type);
      } else if (tree.getKind() == Tree.Kind.PREFIX_DECREMENT) {
        addAnnotationForPrefixDecrement(
            tree.getExpression(), atypeFactory.getAnnotatedType(tree.getExpression()), type);
      } else {
        type.addAnnotation(UNKNOWN);
      }
      return super.visitUnary(tree, type);
    }

    /** A float represents exactly every integer whose magnitude is at most this value. */
    private static final int FLOAT_EXACT_INT_LIMIT = 1 << 24;

    /**
     * Sets the upper-bound type of a prefix decrement expression {@code --x}.
     *
     * <p>A decrement cannot make a value violate a bound such as {@code @LTLengthOf}, so in general
     * the result has the operand's type. However, {@code @UpperBoundLiteral} denotes an exact
     * value, which a decrement changes. A literal operand type yields the decremented literal,
     * after the narrowing that the decrement performs on a {@code byte}, {@code short}, or {@code
     * char}. If the operand is a {@code float} whose value or result might be rounded, the result
     * is {@code @UpperBoundUnknown}. A polymorphic qualifier, or a type variable without a primary
     * annotation that might be instantiated with a literal, yields {@code @UpperBoundUnknown}; then
     * the assignment check rejects the decrement. If the decrement of a {@code byte}, {@code
     * short}, or {@code char} might wrap around to the type's maximum value, the result is
     * {@code @UpperBoundUnknown}.
     *
     * @param operandTree the operand of a prefix decrement expression
     * @param operandType the type of the operand of a prefix decrement expression
     * @param typeDst the type of the prefix decrement expression; this method annotates it
     */
    private void addAnnotationForPrefixDecrement(
        ExpressionTree operandTree, AnnotatedTypeMirror operandType, AnnotatedTypeMirror typeDst) {
      // A primary annotation on a type variable use, such as {@code @LTLengthOf("a") T}, is the
      // operand's qualifier regardless of the type variable's instantiation, so it is handled below
      // like the qualifier of any other type.
      if (operandType instanceof AnnotatedTypeVariable operandTypeVar
          && !operandTypeVar.hasPrimaryAnnotationInHierarchy(UNKNOWN)) {
        AnnotationMirror upper = operandTypeVar.getUpperBound().getAnnotationInHierarchy(UNKNOWN);
        AnnotationMirror lower = operandTypeVar.getLowerBound().getAnnotationInHierarchy(UNKNOWN);
        if (isLiteralOrPoly(upper)
            || isLiteralOrPoly(lower)
            || someLiteralIsSubtype(upper)
            || decrementMightWrap(operandTree, operandType.getUnderlyingType())) {
          typeDst.replaceAnnotation(UNKNOWN);
        } else {
          atypeFactory.replaceAnnotations(operandType, typeDst);
        }
        return;
      }

      AnnotationMirror anno = operandType.getAnnotationInHierarchy(UNKNOWN);
      if (anno == null) {
        typeDst.replaceAnnotation(UNKNOWN);
        return;
      }
      UBQualifier qual = UBQualifier.createUBQualifier(anno, (IndexChecker) checker);
      if (qual.isPoly()) {
        typeDst.replaceAnnotation(UNKNOWN);
      } else if (qual.isLiteral()) {
        int value = ((UpperBoundLiteralQualifier) qual).getValue();
        TypeKind operandKind =
            TypesUtils.unboxedTypeOrSelf(operandType.getUnderlyingType(), types).getKind();
        // The result of the decrement is narrowed to the type of the operand.
        switch (operandKind) {
          case BYTE -> typeDst.replaceAnnotation(createLiteral((byte) (value - 1)));
          case SHORT -> typeDst.replaceAnnotation(createLiteral((short) (value - 1)));
          case CHAR -> typeDst.replaceAnnotation(createLiteral((char) (value - 1)));
          case FLOAT -> {
            // A float represents every integer in [-2^24, 2^24] exactly. Outside that range, the
            // operand or the result might be rounded.
            if (value > -FLOAT_EXACT_INT_LIMIT && value <= FLOAT_EXACT_INT_LIMIT) {
              typeDst.replaceAnnotation(createLiteral(value - 1));
            } else {
              typeDst.replaceAnnotation(UNKNOWN);
            }
          }
          default -> {
            if (value == Integer.MIN_VALUE) {
              // The decrement overflows an int, or yields a long that is not an int.
              typeDst.replaceAnnotation(UNKNOWN);
            } else {
              typeDst.replaceAnnotation(createLiteral(value - 1));
            }
          }
        }
      } else if (decrementMightWrap(operandTree, operandType.getUnderlyingType())) {
        typeDst.replaceAnnotation(UNKNOWN);
      } else {
        typeDst.replaceAnnotation(anno);
      }
    }

    /**
     * Returns true if the decrement of the given operand might wrap around. That is, the operand is
     * a {@code byte}, {@code short}, or {@code char} (possibly boxed) whose value might be the
     * minimum value of its type, so the narrowed result of the decrement might be the type's
     * maximum value. This method does not consider overflow of an {@code int} or {@code long},
     * which the Upper Bound Checker ignores elsewhere.
     *
     * @param operandTree the operand of a decrement
     * @param operandType the Java type of {@code operandTree}
     * @return true if the decrement of {@code operandTree} might wrap around
     */
    private boolean decrementMightWrap(ExpressionTree operandTree, TypeMirror operandType) {
      int minValue;
      switch (TypesUtils.unboxedTypeOrSelf(operandType, types).getKind()) {
        case BYTE -> minValue = Byte.MIN_VALUE;
        case SHORT -> minValue = Short.MIN_VALUE;
        case CHAR -> minValue = Character.MIN_VALUE;
        default -> {
          return false;
        }
      }
      ValueAnnotatedTypeFactory valueATF = getValueAnnotatedTypeFactory();
      Range range =
          ValueCheckerUtils.getPossibleValues(valueATF.getAnnotatedType(operandTree), valueATF);
      return range == null || range.from <= minValue;
    }

    /**
     * Returns true if some {@code @UpperBoundLiteral} qualifier is a subtype of the given
     * annotation, which is the upper bound of a type variable. If so, the type variable might be
     * instantiated with a literal.
     *
     * @param upper an annotation in the upper-bound hierarchy, or null
     * @return true if some {@code @UpperBoundLiteral} qualifier is a subtype of {@code upper}, or
     *     if {@code upper} is null
     */
    private boolean someLiteralIsSubtype(@Nullable AnnotationMirror upper) {
      if (upper == null) {
        return true;
      }
      UBQualifier qual = UBQualifier.createUBQualifier(upper, (IndexChecker) checker);
      if (qual.isUnknown() || qual.isLiteral()) {
        return true;
      } else if (qual.isLessThanLengthQualifier()) {
        return ((LessThanLengthOf) qual).someLiteralIsSubtype();
      } else {
        // Bottom or polymorphic.
        return false;
      }
    }

    /**
     * Returns true if the given annotation is an {@code @UpperBoundLiteral} or a polymorphic
     * qualifier.
     *
     * @param anno an annotation in the upper-bound hierarchy, or null
     * @return true if {@code anno} is an {@code @UpperBoundLiteral} or a polymorphic qualifier
     */
    private boolean isLiteralOrPoly(@Nullable AnnotationMirror anno) {
      if (anno == null) {
        return false;
      }
      UBQualifier qual = UBQualifier.createUBQualifier(anno, (IndexChecker) checker);
      return qual.isLiteral() || qual.isPoly();
    }

    /**
     * If a type returned by a {@link SearchIndexAnnotatedTypeFactory} has a {@link
     * NegativeIndexFor} annotation, then refine the result to be {@link LTEqLengthOf}. This handles
     * this case:
     *
     * <pre>{@code
     * int i = Arrays.binarySearch(a, x);
     * if (i >= 0) {
     *     // do something
     * } else {
     *     i = ~i;
     *     // i is now @LTEqLengthOf("a"), because the bitwise complement of a NegativeIndexFor is an LTL.
     *     for (int j = 0; j < i; j++) {
     *          // j is now a valid index for "a"
     *     }
     * }
     * }</pre>
     *
     * @param searchIndexType the type of an expression in a bitwise complement. For instance, in
     *     {@code ~x}, this is the type of {@code x}.
     * @param typeDst the type of the entire bitwise complement expression. It is modified by this
     *     method.
     */
    private void addAnnotationForBitwiseComplement(
        AnnotatedTypeMirror searchIndexType, AnnotatedTypeMirror typeDst) {
      AnnotationMirror nif = searchIndexType.getPrimaryAnnotation(NegativeIndexFor.class);
      if (nif != null) {
        List<String> arrays =
            AnnotationUtils.getElementValueArray(nif, negativeIndexForValueElement, String.class);
        List<String> negativeOnes = Collections.nCopies(arrays.size(), "-1");
        UBQualifier qual = UBQualifier.createUBQualifier(arrays, negativeOnes);
        typeDst.addAnnotation(convertUBQualifierToAnnotation(qual));
      } else {
        typeDst.addAnnotation(UNKNOWN);
      }
    }

    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree tree, AnnotatedTypeMirror type) {
      // Dataflow refines this type if possible
      type.addAnnotation(UNKNOWN);
      return super.visitCompoundAssignment(tree, type);
    }

    @Override
    public Void visitBinary(BinaryTree tree, AnnotatedTypeMirror type) {
      // This implementation does NOT call getAnnotatedType on the left or right operands.
      // Doing so would lead to re-examination of subexpressions many times (which is too
      // slow).

      // A few small rules for addition/subtraction by 0/1, etc.
      if (TreeUtils.isStringConcatenation(tree)) {
        type.addAnnotation(UNKNOWN);
        return super.visitBinary(tree, type);
      }

      ExpressionTree left = tree.getLeftOperand();
      ExpressionTree right = tree.getRightOperand();
      switch (tree.getKind()) {
        case PLUS, MINUS -> type.addAnnotation(UNKNOWN); // Dataflow refines this type if possible
        case MULTIPLY -> addAnnotationForMultiply(left, right, type);
        case DIVIDE -> addAnnotationForDivide(left, right, type);
        case REMAINDER -> addAnnotationForRemainder(left, right, type);
        case AND -> addAnnotationForAnd(left, right, type);
        case RIGHT_SHIFT, UNSIGNED_RIGHT_SHIFT -> addAnnotationForRightShift(left, right, type);
        default -> {}
      }
      return super.visitBinary(tree, type);
    }

    /**
     * Adds to {@code type} the upper-bound annotation of {@code left >> right} or {@code left >>>
     * right} (case 4), if {@code left} is non-negative. If the type of {@code left} is a literal,
     * the result is the literal of the shifted value if {@code right} is a constant between 0 and
     * 30, and unknown otherwise. If the type of {@code left} is not a literal, the result retains
     * that type, refined by rule 9 if {@code right} is a constant between 0 and 30.
     *
     * @param left the left operand of a right shift expression
     * @param right the shift amount of the right shift expression
     * @param type the type of the right shift expression; this method adds an annotation to it
     */
    private void addAnnotationForRightShift(
        ExpressionTree left, ExpressionTree right, AnnotatedTypeMirror type) {
      LowerBoundAnnotatedTypeFactory lowerBoundATF = getLowerBoundAnnotatedTypeFactory();
      if (lowerBoundATF.isNonNegative(left)) {
        AnnotationMirror annotation =
            getAnnotationInHierarchyNonNull(getAnnotatedType(left), UNKNOWN);
        // For non-negative numbers, right shift is equivalent to division by a power of two.
        // The range of the shift amount is limited to 0..30 to avoid overflows and int/long
        // differences.
        Long shiftAmountLong =
            ValueCheckerUtils.getExactValue(right, getValueAnnotatedTypeFactory());
        // The shift amount, or -1 if it is unknown or out of range.
        int shiftAmount =
            (shiftAmountLong != null && shiftAmountLong >= 0 && shiftAmountLong < Integer.SIZE - 1)
                ? shiftAmountLong.intValue()
                : -1;
        UBQualifier leftQualifier =
            UBQualifier.createUBQualifier(annotation, (IndexChecker) checker);
        if (leftQualifier.isLiteral()) {
          // A literal denotes an exact value, which the shift changes.
          int value = ((UpperBoundLiteralQualifier) leftQualifier).getValue();
          if (shiftAmount != -1 && value >= 0) {
            type.addAnnotation(createLiteral(value >> shiftAmount));
          } else {
            type.addAnnotation(UNKNOWN);
          }
          return;
        }
        if (shiftAmount != -1) {
          int divisor = 1 << shiftAmount;
          // Support average by shift just like for division
          UBQualifier plusDivQualifier = plusTreeDivideByVal(divisor, left);
          if (!plusDivQualifier.isUnknown()) {
            UBQualifier qualifier = leftQualifier.combineFacts(plusDivQualifier);
            annotation = convertUBQualifierToAnnotation(qualifier);
          }
        }
        type.addAnnotation(annotation);
      }
    }

    /**
     * Adds to {@code type} the upper-bound annotation of the bitwise and expression {@code left &
     * right} (case 5). If either argument is non-negative, the and expression retains that
     * argument's upper bound type, unless that type is a literal. If both are non-negative and both
     * types are literals, the result is the literal of their bitwise and. If both are non-negative
     * and exactly one type is a literal, the result is the other type. Otherwise, the result is the
     * combination of the two, as {@link UBQualifier#combineFacts} computes it.
     *
     * @param left an operand of a bitwise and expression
     * @param right the other operand of the bitwise and expression
     * @param type the type of the bitwise and expression; this method adds an annotation to it
     */
    private void addAnnotationForAnd(
        ExpressionTree left, ExpressionTree right, AnnotatedTypeMirror type) {
      LowerBoundAnnotatedTypeFactory lowerBoundATF = getLowerBoundAnnotatedTypeFactory();
      AnnotatedTypeMirror leftType = getAnnotatedType(left);
      AnnotationMirror leftResultAnno = UNKNOWN;
      if (lowerBoundATF.isNonNegative(left)) {
        leftResultAnno = getAnnotationInHierarchyNonNull(leftType, UNKNOWN);
      }

      AnnotatedTypeMirror rightType = getAnnotatedType(right);
      AnnotationMirror rightResultAnno = UNKNOWN;
      if (lowerBoundATF.isNonNegative(right)) {
        rightResultAnno = getAnnotationInHierarchyNonNull(rightType, UNKNOWN);
      }

      UBQualifier leftQual = UBQualifier.createUBQualifier(leftResultAnno, (IndexChecker) checker);
      UBQualifier rightQual =
          UBQualifier.createUBQualifier(rightResultAnno, (IndexChecker) checker);
      if (leftQual.isLiteral() && rightQual.isLiteral()) {
        int leftValue = ((UpperBoundLiteralQualifier) leftQual).getValue();
        int rightValue = ((UpperBoundLiteralQualifier) rightQual).getValue();
        type.addAnnotation(createLiteral(leftValue & rightValue));
      } else if (leftQual.isLiteral()) {
        // The result is at most the literal's value, but it might differ from it, so the result's
        // type must not be a literal, which denotes an exact value.
        type.addAnnotation(rightResultAnno);
      } else if (rightQual.isLiteral()) {
        type.addAnnotation(leftResultAnno);
      } else {
        type.addAnnotation(convertUBQualifierToAnnotation(leftQual.combineFacts(rightQual)));
      }
    }

    /** Gets a sequence tree for a length access tree, or null if it is not a length access. */
    private @Nullable ExpressionTree getLengthSequenceTree(ExpressionTree lengthTree) {
      return IndexUtil.getLengthSequenceTree(lengthTree, imf, processingEnv);
    }

    /**
     * Adds to {@code resultType} the upper-bound annotation of {@code numeratorTree % divisorTree}.
     *
     * <p>If both arguments are non-negative literals, the divisor is non-zero, and converting both
     * arguments to the promoted type of the remainder expression (JLS 5.6) preserves their values,
     * the result is the literal of their remainder. Otherwise, there are two cases where the result
     * has a known upper bound:
     *
     * <ul>
     *   <li>6. if numerator &ge; 0, then numerator % divisor &le; numerator
     *   <li>7. if divisor &ge; 0, then numerator % divisor &lt; divisor
     * </ul>
     *
     * <p>A literal type denotes an exact value, so rule 6 does not apply to a literal numerator.
     *
     * @param numeratorTree the numerator of a remainder expression
     * @param divisorTree the divisor of the remainder expression
     * @param resultType the type of the remainder expression; this method adds an annotation to it
     */
    private void addAnnotationForRemainder(
        ExpressionTree numeratorTree, ExpressionTree divisorTree, AnnotatedTypeMirror resultType) {
      LowerBoundAnnotatedTypeFactory lowerBoundATF = getLowerBoundAnnotatedTypeFactory();
      UBQualifier numerator = UpperBoundUnknownQualifier.UNKNOWN;
      if (lowerBoundATF.isNonNegative(numeratorTree)) {
        numerator =
            UBQualifier.createUBQualifier(
                getAnnotatedType(numeratorTree), UNKNOWN, (IndexChecker) checker);
      }
      UBQualifier divisor = UpperBoundUnknownQualifier.UNKNOWN;
      if (lowerBoundATF.isNonNegative(divisorTree)) {
        divisor =
            UBQualifier.createUBQualifier(
                getAnnotatedType(divisorTree), UNKNOWN, (IndexChecker) checker);
      }
      if (numerator.isLiteral() && divisor.isLiteral()) {
        int numeratorValue = ((UpperBoundLiteralQualifier) numerator).getValue();
        int divisorValue = ((UpperBoundLiteralQualifier) divisor).getValue();
        TypeKind promotedKind =
            promotedNumericKind(TreeUtils.typeOf(numeratorTree), TreeUtils.typeOf(divisorTree));
        // If promotion changes an operand's value, the integer remainder is not the result. The
        // remainder of two exactly-converted values is exact, even in floating point.
        if (divisorValue != 0
            && convertsExactly(numeratorValue, promotedKind)
            && convertsExactly(divisorValue, promotedKind)) {
          resultType.addAnnotation(createLiteral(numeratorValue % divisorValue));
          return;
        }
      }

      UBQualifier result = UpperBoundUnknownQualifier.UNKNOWN;
      // if numerator >= 0, then numerator%divisor <= numerator.  The result might differ from the
      // numerator, so a literal numerator, which denotes an exact value, yields no information.
      if (!numerator.isLiteral()) {
        result = numerator;
      }
      // if divisor >= 0, then numerator%divisor < divisor
      result = result.combineFacts(divisor.plusOffset(1));
      resultType.addAnnotation(convertUBQualifierToAnnotation(result));
    }

    /**
     * Implements two cases (8 and 9):
     *
     * <ul>
     *   <li>8. If the numerator is an array length access of an array with non-zero length, and the
     *       divisor is greater than one, glb the result with an LTL of the array.
     *   <li>9. if numeratorTree is a + b and divisor is greater than 1, and a and b are less than
     *       the length of some sequence, then (a + b) / divisor is less than the length of that
     *       sequence.
     * </ul>
     */
    private void addAnnotationForDivide(
        ExpressionTree numeratorTree, ExpressionTree divisorTree, AnnotatedTypeMirror resultType) {

      Long divisor = ValueCheckerUtils.getExactValue(divisorTree, getValueAnnotatedTypeFactory());
      if (divisor == null) {
        resultType.addAnnotation(UNKNOWN);
        return;
      }

      UBQualifier result = UpperBoundUnknownQualifier.UNKNOWN;
      UBQualifier numerator =
          UBQualifier.createUBQualifier(
              getAnnotatedType(numeratorTree), UNKNOWN, (IndexChecker) checker);
      if (numerator.isLessThanLengthQualifier()) {
        result = ((LessThanLengthOf) numerator).divide(divisor.intValue());
      }
      result = result.combineFacts(plusTreeDivideByVal(divisor.intValue(), numeratorTree));

      ExpressionTree numeratorSequenceTree = getLengthSequenceTree(numeratorTree);
      // If the numerator is an array length access of an array with non-zero length, and the
      // divisor is greater than one, glb the result with an LTL of the array.
      TreePath numeratorPath = getPath(numeratorTree);
      if (numeratorSequenceTree != null && divisor > 1 && numeratorPath != null) {
        String arrayName = numeratorSequenceTree.toString();
        int minlen =
            getValueAnnotatedTypeFactory()
                .getMinLenFromString(arrayName, numeratorTree, numeratorPath);
        if (minlen > 0) {
          result = result.combineFacts(UBQualifier.createUBQualifier(arrayName, "0"));
        }
      }

      resultType.addAnnotation(convertUBQualifierToAnnotation(result));
    }

    /**
     * If {@code numeratorTree} is "a + b" and {@code divisor} is greater than 1, and a and b are
     * less than the length of some sequence, then "(a + b) / divisor" is less than the length of
     * that sequence.
     *
     * @param divisor the divisor
     * @param numeratorTree an addition tree that is divided by {@code divisor}
     * @return a qualifier for the division
     */
    private UBQualifier plusTreeDivideByVal(int divisor, ExpressionTree numeratorTree) {
      numeratorTree = TreeUtils.withoutParens(numeratorTree);
      if (divisor < 2 || numeratorTree.getKind() != Tree.Kind.PLUS) {
        return UpperBoundUnknownQualifier.UNKNOWN;
      }
      BinaryTree plusTree = (BinaryTree) numeratorTree;
      UBQualifier left =
          UBQualifier.createUBQualifier(
              getAnnotatedType(plusTree.getLeftOperand()), UNKNOWN, (IndexChecker) checker);
      UBQualifier right =
          UBQualifier.createUBQualifier(
              getAnnotatedType(plusTree.getRightOperand()), UNKNOWN, (IndexChecker) checker);
      if (left.isLessThanLengthQualifier() && right.isLessThanLengthQualifier()) {
        LessThanLengthOf leftLTL = (LessThanLengthOf) left;
        LessThanLengthOf rightLTL = (LessThanLengthOf) right;
        List<String> sequences = new ArrayList<>();
        for (String sequence : leftLTL.getSequences()) {
          if (rightLTL.isLessThanLengthOf(sequence) && leftLTL.isLessThanLengthOf(sequence)) {
            sequences.add(sequence);
          }
        }
        if (!sequences.isEmpty()) {
          return UBQualifier.createUBQualifier(sequences, Collections.emptyList());
        }
      }

      return UpperBoundUnknownQualifier.UNKNOWN;
    }

    /**
     * Special handling for Math.random: Math.random() * array.length is LTL array. Same for
     * Random.nextDouble. Case 10.
     */
    private boolean checkForMathRandomSpecialCase(
        ExpressionTree randTree, ExpressionTree seqLenTree, AnnotatedTypeMirror type) {

      ExpressionTree seqTree = getLengthSequenceTree(seqLenTree);

      if (randTree instanceof MethodInvocationTree mitree && seqTree != null) {

        if (imf.isMathRandom(mitree, processingEnv)) {
          // Okay, so this is Math.random() * array.length, which must be NonNegative
          type.addAnnotation(createLTLengthOfAnnotation(seqTree.toString()));
          return true;
        }

        if (imf.isRandomNextDouble(mitree, processingEnv)) {
          // Okay, so this is Random.nextDouble() * array.length, which must be
          // NonNegative
          type.addAnnotation(createLTLengthOfAnnotation(seqTree.toString()));
          return true;
        }
      }

      return false;
    }

    private void addAnnotationForMultiply(
        ExpressionTree leftExpr, ExpressionTree rightExpr, AnnotatedTypeMirror type) {
      // Special handling for multiplying an array length by a random variable.
      if (checkForMathRandomSpecialCase(rightExpr, leftExpr, type)
          || checkForMathRandomSpecialCase(leftExpr, rightExpr, type)) {
        return;
      }
      type.addAnnotation(UNKNOWN);
    }
  }

  /**
   * Returns the primitive type kind to which numeric operands of the given types are promoted (JLS
   * 5.6), or NONE if it cannot be determined.
   *
   * @param type1 the type of an operand
   * @param type2 the type of another operand, or null if there is only one operand
   * @return the promoted primitive type kind, or NONE if it cannot be determined
   */
  private TypeKind promotedNumericKind(TypeMirror type1, @Nullable TypeMirror type2) {
    // unboxedTypeOrSelf also unboxes a type variable whose bound is a boxed primitive.
    TypeKind kind1 = TypesUtils.unboxedTypeOrSelf(type1, types).getKind();
    TypeKind kind2 = type2 == null ? kind1 : TypesUtils.unboxedTypeOrSelf(type2, types).getKind();
    // widenedNumericType returns NONE if either kind is not numeric.
    return TypeKindUtils.widenedNumericType(kind1, kind2);
  }

  /**
   * Returns true if converting the value of the given expression to the primitive type {@code kind}
   * might round it, as converting an {@code int} to {@code float} or a {@code long} to {@code
   * double} might.
   *
   * @param tree an expression of a numeric type
   * @param kind the primitive type kind to which the value of {@code tree} is converted
   * @return true if converting the value of {@code tree} to {@code kind} might round it
   */
  private boolean conversionMightRound(ExpressionTree tree, TypeKind kind) {
    TypeKind treeKind = TypesUtils.unboxedTypeOrSelf(TreeUtils.typeOf(tree), types).getKind();
    return switch (kind) {
      case FLOAT -> treeKind == TypeKind.INT || treeKind == TypeKind.LONG;
      case DOUBLE -> treeKind == TypeKind.LONG;
      default -> false;
    };
  }

  /**
   * Returns true if converting {@code value} to the primitive type {@code kind} preserves its
   * value. Returns false if {@code kind} is not a numeric primitive kind.
   *
   * @param value an integer value
   * @param kind the primitive type kind to which {@code value} is converted
   * @return true if converting {@code value} to {@code kind} preserves its value
   */
  private static boolean convertsExactly(int value, TypeKind kind) {
    return switch (kind) {
      case INT, LONG, DOUBLE -> true;
      case FLOAT -> (long) (float) value == value;
      default -> false;
    };
  }

  /**
   * {@inheritDoc}
   *
   * <p>A literal qualifier denotes an exact value. If the narrowing conversion changes that value,
   * as {@code (char) -1} does, then this method returns {@code @UpperBoundUnknown} in place of the
   * literal qualifier.
   */
  @Override
  public AnnotationMirrorSet getNarrowedAnnotations(
      AnnotationMirrorSet annos, TypeKind typeKind, TypeKind narrowedTypeKind) {
    return discardChangedLiteral(annos, narrowedTypeKind);
  }

  /**
   * {@inheritDoc}
   *
   * <p>A literal qualifier denotes an exact value. If the widening conversion changes that value,
   * as converting {@code 16777219} to {@code float} does, then this method returns
   * {@code @UpperBoundUnknown} in place of the literal qualifier.
   */
  @Override
  public AnnotationMirrorSet getWidenedAnnotations(
      AnnotationMirrorSet annos, TypeKind typeKind, TypeKind widenedTypeKind) {
    return discardChangedLiteral(annos, widenedTypeKind);
  }

  /**
   * If {@code annos} contains a literal qualifier whose value is changed by conversion to {@code
   * kind}, returns a copy of {@code annos} with {@code @UpperBoundUnknown} in place of the literal
   * qualifier. Otherwise, returns {@code annos}.
   *
   * @param annos annotations on a value of primitive or boxed primitive type
   * @param kind the primitive type kind to which the value is converted
   * @return {@code annos}, with the literal qualifier replaced by {@code @UpperBoundUnknown} if the
   *     conversion changes the literal's value
   */
  private AnnotationMirrorSet discardChangedLiteral(AnnotationMirrorSet annos, TypeKind kind) {
    AnnotationMirror anno = qualHierarchy.findAnnotationInHierarchy(annos, UNKNOWN);
    if (anno == null) {
      return annos;
    }
    UBQualifier qualifier = UBQualifier.createUBQualifier(anno, (IndexChecker) checker);
    if (!qualifier.isLiteral()) {
      return annos;
    }
    int value = ((UpperBoundLiteralQualifier) qualifier).getValue();
    boolean unchanged =
        switch (kind) {
          case BYTE -> (byte) value == value;
          case SHORT -> (short) value == value;
          case CHAR -> (char) value == value;
          case FLOAT -> convertsExactly(value, TypeKind.FLOAT);
          default -> true;
        };
    if (unchanged) {
      return annos;
    }
    AnnotationMirrorSet result = new AnnotationMirrorSet(annos);
    result.remove(anno);
    result.add(UNKNOWN);
    return result;
  }

  /**
   * Creates a @{@link UpperBoundLiteral} annotation.
   *
   * @param i the integer
   * @return a @{@link UpperBoundLiteral} annotation
   */
  public AnnotationMirror createLiteral(int i) {
    return switch (i) {
      case -1 -> NEGATIVEONE;
      case 0 -> ZERO;
      case 1 -> ONE;
      default ->
          new AnnotationBuilder(getProcessingEnv(), UpperBoundLiteral.class)
              .setValue("value", i)
              .build();
    };
  }

  /**
   * Convert the internal representation to an annotation.
   *
   * @param qualifier a UBQualifier
   * @return an annotation corresponding to the given qualifier
   */
  public AnnotationMirror convertUBQualifierToAnnotation(UBQualifier qualifier) {
    if (qualifier.isUnknown()) {
      return UNKNOWN;
    } else if (qualifier.isBottom()) {
      return BOTTOM;
    } else if (qualifier.isPoly()) {
      return POLY;
    } else if (qualifier.isLiteral()) {
      return createLiteral(((UpperBoundLiteralQualifier) qualifier).getValue());
    }

    LessThanLengthOf ltlQualifier = (LessThanLengthOf) qualifier;
    return ltlQualifier.convertToAnnotation(processingEnv);
  }

  /**
   * Returns the upper bound qualifier that the {@code @LessThan} type of the given tree implies,
   * using the fact that the value of the tree is less than each expression in that type. If both
   * the tree and an expression are integral, then the tree's value plus 1 is at most the
   * expression's value.
   *
   * @param tree an expression
   * @param treePath the path to {@code tree}
   * @return the upper bound qualifier that the {@code @LessThan} type of {@code tree} implies, or
   *     null if there is none
   */
  @Nullable UBQualifier fromLessThan(ExpressionTree tree, TreePath treePath) {
    List<String> lessThanExpressions =
        getLessThanAnnotatedTypeFactory().getLessThanExpressions(tree);
    if (lessThanExpressions == null) {
      return null;
    }
    return fromLessThanOrEqual(tree, treePath, lessThanExpressions, true);
  }

  /**
   * Returns the upper bound qualifier that the {@code @LessThan} type of the given tree implies,
   * using only the fact that the value of the tree is at most each expression in that type.
   *
   * @param tree an expression
   * @param treePath the path to {@code tree}
   * @return the upper bound qualifier that the {@code @LessThan} type of {@code tree} implies, or
   *     null if there is none
   */
  @Nullable UBQualifier fromLessThanOrEqual(ExpressionTree tree, TreePath treePath) {
    List<String> lessThanExpressions =
        getLessThanAnnotatedTypeFactory().getLessThanExpressions(tree);
    if (lessThanExpressions == null) {
      return null;
    }
    return fromLessThanOrEqual(tree, treePath, lessThanExpressions, false);
  }

  /**
   * Returns the upper bound qualifier that the given expressions, each of which the value of the
   * given tree is less than, imply for the tree.
   *
   * @param tree an expression
   * @param treePath the path to {@code tree}
   * @param lessThanExpressions expressions that the value of {@code tree} is less than
   * @param strict if true, use the fact that the value of {@code tree} plus 1 is at most the value
   *     of each integral expression, if {@code tree} is integral; if false, use only the fact that
   *     the value of {@code tree} is at most the value of each expression
   * @return the upper bound qualifier that {@code lessThanExpressions} imply for {@code tree}, or
   *     null if there is none
   */
  private @Nullable UBQualifier fromLessThanOrEqual(
      Tree tree, TreePath treePath, List<String> lessThanExpressions, boolean strict) {
    // `x < y` implies `x + 1 <= y` only if both are integral.  If `limit` is a `double` whose value
    // is 9.5 and whose type is @LTLengthOf("a"), `j` is 9, and `a.length` is 10, then `j < limit`,
    // but `j + 1` is not less than `a.length`.
    boolean stepTreeValue = strict && isIntegralType(TreeUtils.typeOf(tree));
    UBQualifier ubQualifier = null;
    for (String expression : lessThanExpressions) {
      JavaExpressionAndOffset exprAndOffset;
      try {
        exprAndOffset = getExpressionAndOffsetFromJavaExpressionString(expression, treePath);
      } catch (JavaExpressionParseException e) {
        // Do not report the error here; that would duplicate the one that DependentTypesHelper
        // issues for the `@LessThan` annotation that supplied the expression.  Skipping the
        // expression only loses precision.
        exprAndOffset = null;
      }
      if (exprAndOffset == null) {
        continue;
      }
      JavaExpression je = exprAndOffset.expression();
      String offset = exprAndOffset.offset();

      if (!CFAbstractStore.canInsertJavaExpression(je)) {
        continue;
      }
      // The Upper Bound Checker gives a `float` that is converted from an integral value the type
      // of that value, but rounding might make the `float` greater than the integral value.  If
      // `n` is 67108870 and has type `@LTLengthOf("a")`, `a.length` is 67108871, and `i` is
      // 67108871, then `f = n` is 67108872.0f, so `i < f` holds although `i` is not less than
      // `a.length`.
      if (TypeKindUtils.primitiveOrBoxedToTypeKind(je.getType()) == TypeKind.FLOAT) {
        continue;
      }
      CFStore store = getStoreBefore(tree);
      if (store == null) {
        throw new BugInCF(
            "cannot find store before tree: " + TreeUtils.toStringTruncated(tree, 60));
      }
      CFValue value = store.getValue(je);
      if (value != null && value.getAnnotations().size() == 1) {
        AnnotationMirror anno =
            qualHierarchy.findAnnotationInHierarchy(value.getAnnotations(), UNKNOWN);
        if (anno == null) {
          throw new BugInCF("cannot find annotation in hierarchy: " + value.getAnnotations());
        }
        UBQualifier newUBQ =
            UBQualifier.createUBQualifier(anno, negateConstant(offset), (IndexChecker) checker);
        if (!newUBQ.isLessThanLengthQualifier()) {
          // A literal qualifier denotes the exact value of je, not an upper bound on the value of
          // tree. For example, y <= five does not imply that y is 5.  Likewise, a polymorphic
          // qualifier might be instantiated with a literal qualifier.
          continue;
        }
        if (stepTreeValue && isIntegralType(je.getType())) {
          newUBQ = newUBQ.plusOffset(1);
        }
        if (ubQualifier == null) {
          ubQualifier = newUBQ;
        } else {
          ubQualifier = ubQualifier.combineFacts(newUBQ);
        }
      }
    }
    return ubQualifier;
  }

  /**
   * Returns true if every value of the given type is integral: if the type is an integral primitive
   * type, its boxed type, or a type variable whose upper bound is such a type.
   *
   * @param type a type
   * @return true if every value of {@code type} is integral
   */
  private static boolean isIntegralType(@Nullable TypeMirror type) {
    if (type == null) {
      return false;
    } else if (TypesUtils.isIntegralPrimitiveOrBoxed(type)) {
      return true;
    } else if (type instanceof TypeVariable typeVariable) {
      return isIntegralType(typeVariable.getUpperBound());
    } else {
      return false;
    }
  }
}
