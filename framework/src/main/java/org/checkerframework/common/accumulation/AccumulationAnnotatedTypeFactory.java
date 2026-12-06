package org.checkerframework.common.accumulation;

import com.github.javaparser.ParseProblemException;
import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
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
import javax.lang.model.util.Elements;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.accumulation.AccumulationChecker.AliasAnalysis;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.returnsreceiver.ReturnsReceiverAnnotatedTypeFactory;
import org.checkerframework.common.returnsreceiver.ReturnsReceiverChecker;
import org.checkerframework.common.returnsreceiver.qual.This;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.ElementQualifierHierarchy;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.treeannotator.ListTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeSystemError;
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
   * <p>This implementation returns {@code receiverAnno}, because this class does not know what an
   * invocation accumulates. Subclasses can override it.
   *
   * @param tree an invocation of a method that returns its receiver
   * @param receiverAnno the annotation on the receiver of {@code tree} before the invocation, or
   *     null if there is none
   * @return the annotation on the receiver of {@code tree} after the invocation, or null if there
   *     is none
   */
  protected @Nullable AnnotationMirror receiverAnnotationAfterInvocation(
      MethodInvocationTree tree, @Nullable AnnotationMirror receiverAnno) {
    return receiverAnno;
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
   */
  @Override
  protected void applyInferredAnnotations(AnnotatedTypeMirror type, AccumulationValue inferred) {
    super.applyInferredAnnotations(type, inferred);
    AnnotationMirror inferredAnno =
        qualHierarchy.findAnnotationInHierarchy(inferred.getAnnotations(), top);
    AnnotationMirror primary = type.getPrimaryAnnotationInHierarchy(top);
    if (inferredAnno != null
        && primary != null
        && (isPredicate(inferredAnno) || isPredicate(primary))) {
      type.replaceAnnotation(inferredAnno);
    }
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
        AnnotationMirror glbAnno;
        if (receiverTree == null) {
          glbAnno = returnAnno;
        } else {
          AnnotatedTypeMirror receiverType = getAnnotatedType(receiverTree);
          // The type of the receiver after the call.  The return type describes the value after
          // the call, so it must not be combined with the type of the receiver before the call.
          AnnotationMirror receiverAnno =
              receiverAnnotationAfterInvocation(
                  tree, receiverType.getPrimaryAnnotationInHierarchy(top));
          glbAnno =
              qualHierarchy.greatestLowerBoundShallow(
                  returnAnno,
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
      return Collections.emptyList();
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
   *       then P is a subtype of the accumulator only if P is that predicate.
   *   <li>A predicate P is a subtype of another predicate Q iff P implies Q, as decided by the
   *       extension point {@link #isPredicateSubtype(String, String)}.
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

      if (isPolymorphicQualifier(a1) && isPolymorphicQualifier(a2)) {
        return a1;
      } else if (isPolymorphicQualifier(a1) || isPolymorphicQualifier(a2)) {
        return bottom;
      }

      // If either is a predicate, then both should be converted to predicates and and-ed.
      if (isPredicate(a1) || isPredicate(a2)) {
        String a1Pred = convertToPredicate(a1);
        String a2Pred = convertToPredicate(a2);
        // check for top
        if (a1Pred.isEmpty()) {
          return a2;
        } else if (a2Pred.isEmpty()) {
          return a1;
        } else {
          return createPredicateAnnotation("(" + a1Pred + ") && (" + a2Pred + ")");
        }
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
      if (AnnotationUtils.areSame(a1, bottom)) {
        return a2;
      } else if (AnnotationUtils.areSame(a2, bottom)) {
        return a1;
      }

      if (isPolymorphicQualifier(a1) && isPolymorphicQualifier(a2)) {
        return a1;
      } else if (isPolymorphicQualifier(a1) || isPolymorphicQualifier(a2)) {
        return top;
      }

      // If either is a predicate, then both should be converted to predicates and or-ed.
      if (isPredicate(a1) || isPredicate(a2)) {
        String a1Pred = convertToPredicate(a1);
        String a2Pred = convertToPredicate(a2);
        // check for top
        if (a1Pred.isEmpty()) {
          return a1;
        } else if (a2Pred.isEmpty()) {
          return a2;
        } else {
          return createPredicateAnnotation("(" + a1Pred + ") || (" + a2Pred + ")");
        }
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
     * {@inheritDoc}
     *
     * <p>isSubtype in this type system is subset.
     */
    @Override
    public boolean isSubtypeQualifiers(AnnotationMirror subAnno, AnnotationMirror superAnno) {
      if (AnnotationUtils.areSame(subAnno, bottom)) {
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
          return "".equals(convertToPredicate(superAnno));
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
          // "true" or "a || b" as predicate syntax rather than as an atom.
          return subPred.equals(superPred);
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
   * <p>An unsatisfiable {@code p}, such as {@code "(b) && (!b)"}, is not a subtype of any predicate
   * other than itself and top, even though it vacuously implies every predicate. Likewise, {@code
   * p} is not a subtype of any predicate other than itself and top if some operand of a {@code &&}
   * or {@code ||} operator in {@code p} is unsatisfiable. For example, {@code "(b && !b) || a"} is
   * not a subtype of {@code "a"}.
   *
   * <p>If either predicate is unparsable, or if the two predicates contain more than {@link
   * #MAX_NAMES_FOR_IMPLICATION} distinct method names, then this implementation conservatively
   * returns true only if the predicates are equal, or if the prospective supertype ({@code q}) is
   * equivalent to top (that is, the empty string).
   *
   * @param p a predicate
   * @param q another predicate
   * @return true if p is a subtype of q
   */
  protected boolean isPredicateSubtype(String p, String q) {
    if ("".equals(q) || p.equals(q)) {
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
    Set<String> nameSet = new LinkedHashSet<>();
    for (NameExpr name : pExpr.findAll(NameExpr.class)) {
      nameSet.add(name.getNameAsString());
    }
    for (NameExpr name : qExpr.findAll(NameExpr.class)) {
      nameSet.add(name.getNameAsString());
    }
    if (nameSet.size() > MAX_NAMES_FOR_IMPLICATION) {
      return false;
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
   * Returns true if every element of {@code values} can be represented as a name in a predicate.
   * For example, {@code "a"} can, but {@code "true"} and {@code "a || b"} cannot.
   *
   * @param values accumulated values
   * @return true if every element of {@code values} can be a name in a predicate
   */
  private static boolean areAllPredicateNames(Collection<String> values) {
    for (String value : values) {
      // isKeyword is also true for the literals true, false, and null.
      if (!SourceVersion.isIdentifier(value) || SourceVersion.isKeyword(value)) {
        return false;
      }
    }
    return true;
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
      evaluatePredicate(Collections.emptyList(), pred);
    } catch (UserError ue) {
      return ue.getLocalizedMessage();
    }
    return null;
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
   * logical complement, and boolean literal nodes.
   *
   * @param expression a JavaParser boolean expression
   * @param trueVariables the names of the variables that should be considered "true"; all other
   *     literals are considered "false"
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
   * {@code "b"}, which does not imply {@code "!a"}. (The result is an accumulator if some element
   * of {@code values} cannot be represented as a name in a predicate.)
   *
   * <p>If the computation would create a large expression, then the result is the conjunction of
   * {@code values} and of names that the predicate requires, which is sound but imprecise.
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
    AnnotationMirror valuesAnno = createAccumulatorAnnotation(valuesList);
    String pred = convertToPredicate(predicateAnno);
    if (pred.isEmpty() || !areAllPredicateNames(valuesList)) {
      return valuesAnno;
    }
    // The values are known to be accumulated, and nothing is known about other values.
    String valuesPred = convertToPredicate(valuesAnno);
    AnnotationMirror valuesPredAnno = createPredicateAnnotation(valuesPred);
    Expression expr;
    try {
      expr = StaticJavaParser.parseExpression(pred);
    } catch (ParseProblemException e) {
      // The visitor reports the unparsable predicate.
      return valuesPredAnno;
    }
    for (String value : valuesList) {
      List<NameExpr> nameOccurrences = expr.findAll(NameExpr.class);
      if (nameOccurrences.stream().noneMatch(n -> n.getNameAsString().equals(value))) {
        continue;
      }
      // Forgetting a name can double the size of the expression.
      if (2 * nameOccurrences.size() > MAX_NAME_OCCURRENCES_FOR_ACCUMULATION) {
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
   * @param expr a JavaParser boolean expression
   * @param name a name that might appear in {@code expr}
   * @return {@code expr[name:=true] || expr[name:=false]}, or {@code expr} if {@code name} does not
   *     appear in it
   */
  private static Expression forgetName(Expression expr, String name) {
    if (expr.findAll(NameExpr.class, n -> n.getNameAsString().equals(name)).isEmpty()) {
      return expr;
    }
    return new BinaryExpr(
        new EnclosedExpr(substituteName(expr, name, true)),
        new EnclosedExpr(substituteName(expr, name, false)),
        BinaryExpr.Operator.OR);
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
      String result = AnnotationUtils.getElementValueOrNull(anno, "value", String.class, false);
      return result == null ? "" : result;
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
   * Returns true if anno is a predicate annotation.
   *
   * @param anno an annotation
   * @return true if anno is a predicate annotation
   */
  protected boolean isPredicate(AnnotationMirror anno) {
    return predicate != null && areSameByClass(anno, predicate);
  }
}
