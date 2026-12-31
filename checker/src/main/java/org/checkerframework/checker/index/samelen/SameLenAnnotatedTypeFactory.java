package org.checkerframework.checker.index.samelen;

import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import java.lang.annotation.Annotation;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.function.Function;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Name;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import org.checkerframework.checker.index.IndexMethodIdentifier;
import org.checkerframework.checker.index.IndexUtil;
import org.checkerframework.checker.index.qual.PolyLength;
import org.checkerframework.checker.index.qual.PolySameLen;
import org.checkerframework.checker.index.qual.SameLen;
import org.checkerframework.checker.index.qual.SameLenBottom;
import org.checkerframework.checker.index.qual.SameLenUnknown;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.dataflow.expression.ArrayCreation;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.ValueLiteral;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.ElementQualifierHierarchy;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.treeannotator.ListTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;

/**
 * The SameLen Checker is used to determine whether there are multiple fixed-length sequences (such
 * as arrays or strings) in a program that share the same length. It is part of the Index Checker,
 * and is used as a subchecker by the Index Checker's components.
 *
 * <p>This type factory adds extra expressions to @SameLen annotations when necessary. For example,
 * the full version of the type {@code @SameLen({"a","b"})} should include "a", "b", and whatever is
 * in the @SameLen types for "a" and for "b".
 *
 * <p>Also, every sequence s should have type @SameLen("s"). However, sometimes the sequence has
 * no @SameLen annotation, and users might write the annotation without the variable itself, as in
 *
 * <pre>{@code @SameLen("b") String a;}</pre>
 *
 * rather than the more pedantic
 *
 * <pre>{@code @SameLen({"a", "b"}) String a;}</pre>
 *
 * <p>Here are two specific examples where this annotated type factory refines types:
 *
 * <ul>
 *   <li>User-written SameLen: If a variable is declared with a user-written {@code @SameLen}
 *       annotation, then the type of the new variable is the union of the user-written arrays in
 *       the annotation and the arrays listed in the SameLen types of each of those arrays.
 *   <li>New array: The type of an expression of the form {@code new T[a.length]} is the union of
 *       the SameLen type of {@code a} and the arrays listed in {@code a}'s SameLen type.
 * </ul>
 */
public class SameLenAnnotatedTypeFactory extends BaseAnnotatedTypeFactory {

  /** The @{@link SameLenUnknown} annotation. */
  public final AnnotationMirror UNKNOWN =
      AnnotationBuilder.fromClass(elements, SameLenUnknown.class);

  /** The @{@link SameLenBottom} annotation. */
  private final AnnotationMirror BOTTOM =
      AnnotationBuilder.fromClass(elements, SameLenBottom.class);

  /** The @{@link PolySameLen} annotation. */
  private final AnnotationMirror POLY = AnnotationBuilder.fromClass(elements, PolySameLen.class);

  /** The SameLen.value field/element. */
  final ExecutableElement sameLenValueElement =
      TreeUtils.getMethod(SameLen.class, "value", 0, processingEnv);

  /** Predicates about method calls. */
  @SuppressWarnings("this-escape")
  private final IndexMethodIdentifier imf = new IndexMethodIdentifier(this);

  /** Create a new SameLenAnnotatedTypeFactory. */
  @SuppressWarnings("this-escape")
  public SameLenAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);

    addAliasedTypeAnnotation(PolyLength.class, POLY);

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
        Arrays.asList(SameLen.class, SameLenBottom.class, SameLenUnknown.class, PolySameLen.class));
  }

  @Override
  protected QualifierHierarchy createQualifierHierarchy() {
    return new SameLenQualifierHierarchy(this.getSupportedTypeQualifiers(), elements);
  }

  // Handles case "user-written SameLen"
  @Override
  public AnnotatedTypeMirror getAnnotatedTypeLhs(Tree tree) {
    AnnotatedTypeMirror atm = super.getAnnotatedTypeLhs(tree);

    if (tree instanceof VariableTree vt) {
      AnnotationMirror sameLenAnno = atm.getPrimaryAnnotation(SameLen.class);
      if (sameLenAnno != null) {
        JavaExpression je = JavaExpression.fromVariableTree(vt);
        String varName = je.toString();

        List<String> exprs =
            AnnotationUtils.getElementValueArray(sameLenAnno, sameLenValueElement, String.class);
        exprs.remove(varName);
        if (exprs.isEmpty()) {
          atm.replaceAnnotation(UNKNOWN);
        } else {
          atm.replaceAnnotation(createSameLen(exprs));
        }
      }
    }

    return atm;
  }

  /**
   * Returns true if the given expression can appear in a @SameLen annotation.
   *
   * @param expr an expression
   * @return true if {@code expr} can appear in a @SameLen annotation
   */
  public static boolean mayAppearInSameLen(JavaExpression expr) {
    return !expr.containsUnknown()
        && !(expr instanceof ArrayCreation)
        && !(expr instanceof ClassName)
        // avoid SameLen expressions with e.g. literal String constants
        && !(expr instanceof ValueLiteral)
        // Big expressions cause a stack overflow in JavaExpressionParseUtil.
        // So limit them to an arbitrary length of 999.
        && expr.toString().length() < 1000;
  }

  /**
   * The qualifier hierarchy for the SameLen type system. Most types are distinct and at the same
   * level: for instance @SameLen("a") and @SameLen("b") have nothing in common. However, if one
   * type includes even one overlapping name, then the types have to be the same:
   * so @SameLen({"a","b","c"}) and @SameLen({"c","f","g"}) are actually the same type -- both
   * should usually be replaced by a SameLen with the union of the lists of names.
   */
  private final class SameLenQualifierHierarchy extends ElementQualifierHierarchy {

    /**
     * Creates a SameLenQualifierHierarchy from the given classes.
     *
     * @param qualifierClasses classes of annotations that are the qualifiers
     * @param elements element utils
     */
    public SameLenQualifierHierarchy(
        Set<Class<? extends Annotation>> qualifierClasses, Elements elements) {
      super(qualifierClasses, elements, SameLenAnnotatedTypeFactory.this);
    }

    @Override
    public AnnotationMirror getTopAnnotation(AnnotationMirror start) {
      return UNKNOWN;
    }

    /**
     * If the collections are both non-empty and disjoint, returns null. Otherwise, returns their
     * union. The collections must not contain duplicates.
     *
     * @param c1 a collection of Strings (intended to be the value argument of a SameLen annotation)
     * @param c2 another collection of Strings
     * @return if the two inputs are disjoint (i.e., have no elements in common) and both are
     *     non-empty, returns null. Otherwise, returns the union of the two collections (which, if
     *     one collection is empty, is just the other collection). The result is sorted.
     */
    private @Nullable Collection<String> unionIfNotDisjoint(
        Collection<String> c1, Collection<String> c2) {
      if (c1.isEmpty()) {
        return c2;
      } else if (c2.isEmpty()) {
        return c1;
      }
      Set<String> result = new TreeSet<>(c1);
      boolean disjoint = true;
      for (String s : c2) {
        if (!result.add(s)) {
          disjoint = false;
        }
      }
      if (!disjoint) {
        return result;
      } else {
        return null;
      }
    }

    // The GLB of two SameLen annotations is the union of the two sets of arrays, or is bottom
    // if the sets do not intersect.
    @Override
    public AnnotationMirror greatestLowerBoundQualifiers(AnnotationMirror a1, AnnotationMirror a2) {
      if (areSameByClass(a1, SameLen.class) && areSameByClass(a2, SameLen.class)) {
        List<String> a1Val =
            AnnotationUtils.getElementValueArray(a1, sameLenValueElement, String.class);
        List<String> a2Val =
            AnnotationUtils.getElementValueArray(a2, sameLenValueElement, String.class);

        Collection<String> exprs = unionIfNotDisjoint(a1Val, a2Val);
        if (exprs == null) {
          return BOTTOM;
        } else {
          return createSameLen(exprs);
        }
      } else {
        // If one of the annotations is top, the glb is the other annotation; otherwise
        // bottom.
        if (areSameByClass(a1, SameLenUnknown.class)) {
          return a2;
        } else if (areSameByClass(a2, SameLenUnknown.class)) {
          return a1;
        } else {
          return BOTTOM;
        }
      }
    }

    // The LUB of two SameLen annotations is the intersection of the two sets of arrays, or is
    // top if they do not intersect.
    @Override
    public AnnotationMirror leastUpperBoundQualifiers(AnnotationMirror a1, AnnotationMirror a2) {
      if (areSameByClass(a1, SameLen.class) && areSameByClass(a2, SameLen.class)) {
        List<String> a1Val =
            AnnotationUtils.getElementValueArray(a1, sameLenValueElement, String.class);
        List<String> a2Val =
            AnnotationUtils.getElementValueArray(a2, sameLenValueElement, String.class);

        if (!Collections.disjoint(a1Val, a2Val)) {
          a1Val.retainAll(a2Val);
          return createSameLen(a1Val);
        } else {
          return UNKNOWN;
        }

      } else {
        // the lub is either one of the annotations (if the other is bottom), or top.
        if (areSameByClass(a1, SameLenBottom.class)) {
          return a2;
        } else if (areSameByClass(a2, SameLenBottom.class)) {
          return a1;
        } else if (areSameByClass(a1, PolySameLen.class) && areSameByClass(a2, PolySameLen.class)) {
          return a1;
        } else {
          return UNKNOWN;
        }
      }
    }

    @Override
    public boolean isSubtypeQualifiers(AnnotationMirror subAnno, AnnotationMirror superAnno) {
      if (areSameByClass(subAnno, SameLenBottom.class)) {
        return true;
      } else if (areSameByClass(superAnno, SameLenUnknown.class)) {
        return true;
      } else if (areSameByClass(subAnno, PolySameLen.class)) {
        return areSameByClass(superAnno, PolySameLen.class);
      } else if (areSameByClass(subAnno, SameLen.class)
          && areSameByClass(superAnno, SameLen.class)) {
        List<String> subArrays =
            AnnotationUtils.getElementValueArray(subAnno, sameLenValueElement, String.class);
        List<String> superArrays =
            AnnotationUtils.getElementValueArray(superAnno, sameLenValueElement, String.class);

        if (subArrays.containsAll(superArrays)) {
          return true;
        }
      }
      return false;
    }
  }

  @Override
  public TreeAnnotator createTreeAnnotator() {
    return new ListTreeAnnotator(super.createTreeAnnotator(), new SameLenTreeAnnotator(this));
  }

  /**
   * SameLen needs a tree annotator in order to properly type the right side of assignments of new
   * arrays that are initialized with the length of another array.
   */
  protected class SameLenTreeAnnotator extends TreeAnnotator {

    public SameLenTreeAnnotator(SameLenAnnotatedTypeFactory factory) {
      super(factory);
    }

    // Case "new array" for "new T[a.length]"
    @Override
    public Void visitNewArray(NewArrayTree tree, AnnotatedTypeMirror type) {
      if (tree.getDimensions().size() == 1) {
        Tree dimensionTree = tree.getDimensions().get(0);
        ExpressionTree sequenceTree =
            IndexUtil.getLengthSequenceTree(dimensionTree, imf, processingEnv);
        if (sequenceTree != null) {
          AnnotationMirror sequenceAnno =
              withoutChangedMeanings(
                  getAnnotatedType(sequenceTree).getPrimaryAnnotationInHierarchy(UNKNOWN),
                  sequenceTree);

          JavaExpression sequenceExpr = JavaExpression.fromTree(sequenceTree);
          if (mayAppearInSameLen(sequenceExpr)) {
            String recString = sequenceExpr.toString();
            if (areSameByClass(sequenceAnno, SameLenUnknown.class)) {
              sequenceAnno = createSameLen(Collections.singletonList(recString));
            } else if (areSameByClass(sequenceAnno, SameLen.class)) {
              // Add the sequence whose length is being used to the annotation.
              List<String> exprs =
                  AnnotationUtils.getElementValueArray(
                      sequenceAnno, sameLenValueElement, String.class);
              int index = Collections.binarySearch(exprs, recString);
              if (index < 0) {
                exprs.add(-index - 1, recString);
                sequenceAnno = createSameLen(exprs);
              }
            }
          }
          type.addAnnotation(sequenceAnno);
        }
      }
      return null;
    }
  }

  /**
   * Find all the sequences that are members of the SameLen annotation associated with the sequence
   * named in sequenceExpression along the current path.
   */
  public List<String> getSameLensFromString(
      String sequenceExpression, Tree tree, TreePath currentPath) {
    AnnotationMirror sameLenAnno;
    try {
      sameLenAnno =
          getAnnotationFromJavaExpressionString(
              sequenceExpression, tree, currentPath, SameLen.class);
    } catch (JavaExpressionParseException e) {
      // ignore parse errors
      return Collections.emptyList();
    }
    if (sameLenAnno == null) {
      return Collections.emptyList();
    }
    return AnnotationUtils.getElementValueArray(sameLenAnno, sameLenValueElement, String.class);
  }

  /**
   * The maximum number of sequences that {@link #getSameLenClosure} examines. It bounds the work
   * for long chains of equal-length facts.
   */
  private static final int MAX_SAME_LEN_CLOSURE_SIZE = 100;

  /**
   * Returns {@code sequences} and the sequences that have the same length as one of them before the
   * reassignment {@code reassignmentTree}, following chains of {@code @SameLen} facts. For example,
   * if {@code b} is {@code @SameLen("c")} and {@code c} is {@code @SameLen("a")}, then the result
   * for {@code b} contains {@code a}.
   *
   * <p>If {@code reassignmentTree} is a simple assignment, the facts about its right-hand side come
   * from the right-hand side's type as well as from the store. That matters for an expression, such
   * as the array access {@code rows[0]} or the array creation {@code new int[b.length]}, whose type
   * the store does not hold.
   *
   * <p>In a constructor or an initializer block, the facts about a field of the current object come
   * only from the store, not from the field's declared type: the field might not yet be assigned,
   * so its declared type might not hold.
   *
   * <p>The declared type of a field of another object, such as {@code other.items}, is
   * viewpoint-adapted: in {@code @SameLen("this.ref")}, "this" means {@code other} rather than the
   * current object.
   *
   * @param sequences Java expressions for sequences
   * @param reassignmentTree a reassignment
   * @param currentPath the path to {@code reassignmentTree}
   * @return {@code sequences} and the sequences that are known to have the same length as one of
   *     them
   */
  public Set<String> getSameLenClosure(
      Collection<String> sequences, ExpressionTree reassignmentTree, TreePath currentPath) {
    ExpressionTree rhs =
        reassignmentTree instanceof AssignmentTree assignment ? assignment.getExpression() : null;
    String rhsString = null;
    if (rhs != null) {
      JavaExpression rhsExpr = JavaExpression.fromTree(rhs);
      // An array creation does not appear in a @SameLen annotation that a programmer writes, but it
      // appears in `sequences` if it was substituted for the reassigned variable.
      // The loop below looks up a field access by its string.  It does not use the type of the
      // field access, which might come from the declared type of a field that is not yet assigned,
      // or might contain an expression whose text denotes something else at the reassignment.
      if (!(rhsExpr instanceof FieldAccess)
          && (mayAppearInSameLen(rhsExpr)
              || (rhsExpr instanceof ArrayCreation && !rhsExpr.containsUnknown()))) {
        rhsString = rhsExpr.toString();
      }
    }
    boolean inConstructor = TreePathUtil.inConstructor(currentPath);
    // `result` holds every sequence discovered so far, which prevents examining one twice.
    Set<String> result = new LinkedHashSet<>(sequences);
    ArrayDeque<String> worklist = new ArrayDeque<>(sequences);
    for (int examined = 0;
        !worklist.isEmpty() && examined < MAX_SAME_LEN_CLOSURE_SIZE;
        examined++) {
      String sequence = worklist.remove();
      // A field of the current object might not yet be assigned in a constructor.
      List<String> sameLens =
          inConstructor && isFieldOfCurrentObject(sequence, currentPath)
              ? getSameLensInStore(sequence, reassignmentTree, currentPath)
              : getAdaptedSameLens(sequence, reassignmentTree, currentPath);
      if (rhs != null && sequence.equals(rhsString)) {
        AnnotationMirror rhsAnno = getAnnotatedType(rhs).getPrimaryAnnotation(SameLen.class);
        if (rhsAnno != null) {
          rhsAnno = withoutChangedMeanings(rhsAnno, rhs);
          if (areSameByClass(rhsAnno, SameLen.class)) {
            sameLens = new ArrayList<>(sameLens);
            sameLens.addAll(
                AnnotationUtils.getElementValueArray(rhsAnno, sameLenValueElement, String.class));
          }
        }
      }
      for (String sameLen : sameLens) {
        if (result.add(sameLen)) {
          worklist.add(sameLen);
        }
      }
    }
    return result;
  }

  /**
   * Returns the sequences in the {@code @SameLen} annotation of {@code sequenceExpression} at
   * {@code tree}, expressed as if they were written at {@code tree}. Like {@link
   * #getSameLensFromString}, this method uses the store, and the declared type if the store has no
   * value. But the declared annotation of a field is written with respect to the field's
   * declaration: if the declared type of the field {@code items} is {@code @SameLen("ref")}, then
   * for {@code other.items}, the annotation means {@code other.ref}, not {@code this.ref}. So this
   * method viewpoint-adapts the declared annotation to the receiver of the field access. It omits
   * an expression that cannot be adapted or whose text denotes something else at {@code tree} (see
   * {@link #keepsMeaning}). An example of the latter is "this.ref", if the class that contains
   * {@code tree} declares a field {@code ref} that hides the inherited field that the annotation
   * names.
   *
   * @param sequenceExpression a Java expression for a sequence
   * @param tree the tree before which to look up the facts
   * @param currentPath the path to {@code tree}
   * @return the sequences that have the same length as {@code sequenceExpression} at {@code tree}
   */
  private List<String> getAdaptedSameLens(
      String sequenceExpression, Tree tree, TreePath currentPath) {
    JavaExpression expr;
    try {
      expr = parseJavaExpressionString(sequenceExpression, currentPath);
    } catch (JavaExpressionParseException e) {
      return Collections.emptyList();
    }
    if (CFAbstractStore.canInsertJavaExpression(expr)) {
      CFStore store = getStoreBefore(tree);
      if (store != null) {
        CFValue value = store.getValue(expr);
        if (value != null) {
          return sameLenValues(value.getAnnotations());
        }
      }
    }
    if (expr instanceof LocalVariable lv) {
      return sameLenValues(getAnnotatedType(lv.getElement()).getPrimaryAnnotations());
    } else if (expr instanceof FieldAccess fa) {
      List<String> declared =
          sameLenValues(getAnnotatedType(fa.getField()).getPrimaryAnnotations());
      List<String> adapted = new ArrayList<>(declared.size());
      for (String declaredString : declared) {
        try {
          JavaExpression declaredExpr =
              StringToJavaExpression.atFieldDecl(declaredString, fa.getField(), checker);
          if (keepsMeaning(declaredExpr, fa, currentPath)) {
            adapted.add(declaredExpr.atFieldAccess(fa.getReceiver()).toString());
          }
        } catch (JavaExpressionParseException e) {
          // Omit an expression that cannot be adapted; that only loses precision.
        }
      }
      return adapted;
    } else {
      return Collections.emptyList();
    }
  }

  /**
   * Returns true if the text of {@code declaredExpr}, viewpoint-adapted to the receiver of {@code
   * fieldAccess}, denotes at {@code currentPath} the object that the declared annotation of the
   * field names. That is not so if:
   *
   * <ul>
   *   <li>the expression might refer to an enclosing instance (see {@link
   *       #mightNameEnclosingInstance}).
   *   <li>the expression contains {@code super} and the field access is to another object:
   *       viewpoint adaptation replaces {@code this}, but not {@code super}, by the receiver.
   *   <li>the class that contains {@code currentPath} declares a field that hides the field that
   *       the expression names, or the text cannot be parsed there.
   * </ul>
   *
   * @param declaredExpr an expression in the declared annotation of the field that {@code
   *     fieldAccess} accesses, parsed at the declaration of the field
   * @param fieldAccess a field access
   * @param currentPath the location at which the adapted expression is used
   * @return true if the text of the adapted expression has the same meaning at {@code currentPath}
   */
  private boolean keepsMeaning(
      JavaExpression declaredExpr, FieldAccess fieldAccess, TreePath currentPath) {
    if (mightNameEnclosingInstance(declaredExpr, fieldAccess.getField())) {
      return false;
    }
    JavaExpression receiver = fieldAccess.getReceiver();
    if (declaredExpr.containsOfClass(SuperReference.class)
        && !(receiver instanceof ThisReference || receiver instanceof SuperReference)) {
      return false;
    }
    JavaExpression adaptedExpr = declaredExpr.atFieldAccess(receiver);
    try {
      return parseJavaExpressionString(adaptedExpr.toString(), currentPath)
          .syntacticEquals(adaptedExpr);
    } catch (JavaExpressionParseException e) {
      return false;
    }
  }

  /**
   * Returns {@code anno}, the SameLen annotation of {@code tree}, without the expressions that come
   * from the declared annotation of a field and whose text denotes something else at {@code tree}
   * (see {@link #keepsMeaning}). For example, suppose that a superclass declares the fields {@code
   * ref} and {@code @SameLen("this.ref") items}, and a subclass declares its own field {@code ref}.
   * In the subclass, the type of {@code this.items} is {@code @SameLen("this.ref")}, but there,
   * "this.ref" denotes the subclass's field, which might have a different length.
   *
   * <p>An annotation in the store must be free of such expressions, because it does not indicate
   * where each expression came from.
   *
   * @param anno the annotation of {@code tree} from the SameLen hierarchy
   * @param tree an expression, or null if it is not known
   * @return {@code anno} without the expressions whose text denotes something else at {@code tree}
   */
  AnnotationMirror withoutChangedMeanings(AnnotationMirror anno, @Nullable Tree tree) {
    if (tree == null || !areSameByClass(anno, SameLen.class)) {
      return anno;
    }
    TreePath path = getPath(tree);
    if (path == null) {
      return anno;
    }
    Set<String> changed = new LinkedHashSet<>();
    collectChangedMeanings(tree, 0, path, changed);
    if (changed.isEmpty()) {
      return anno;
    }
    List<String> kept = new ArrayList<>();
    for (String expr :
        AnnotationUtils.getElementValueArray(anno, sameLenValueElement, String.class)) {
      if (!changed.contains(expr)) {
        kept.add(expr);
      }
    }
    return kept.isEmpty() ? UNKNOWN : createSameLen(kept);
  }

  /**
   * Adds to {@code changed} each expression that the type of {@code tree} might get from the
   * declared annotation of a field, and whose text denotes something else at {@code path}. See
   * {@link #withoutChangedMeanings}.
   *
   * @param tree an expression
   * @param depth the number of array accesses that are applied to {@code tree}
   * @param path the location at which the type of {@code tree} is used
   * @param changed the set to add to
   */
  private void collectChangedMeanings(Tree tree, int depth, TreePath path, Set<String> changed) {
    if (tree instanceof ParenthesizedTree parenthesized) {
      collectChangedMeanings(parenthesized.getExpression(), depth, path, changed);
    } else if (tree instanceof TypeCastTree cast) {
      collectChangedMeanings(cast.getExpression(), depth, path, changed);
    } else if (tree instanceof AssignmentTree assignment) {
      collectChangedMeanings(assignment.getExpression(), depth, path, changed);
    } else if (tree instanceof ConditionalExpressionTree conditional) {
      collectChangedMeanings(conditional.getTrueExpression(), depth, path, changed);
      collectChangedMeanings(conditional.getFalseExpression(), depth, path, changed);
    } else if (tree instanceof ArrayAccessTree arrayAccess) {
      collectChangedMeanings(arrayAccess.getExpression(), depth + 1, path, changed);
    } else if ((tree instanceof MemberSelectTree || tree instanceof IdentifierTree)
        && JavaExpression.fromTree((ExpressionTree) tree) instanceof FieldAccess fieldAccess) {
      AnnotatedTypeMirror type = getAnnotatedType(fieldAccess.getField());
      for (int i = 0; i < depth; i++) {
        if (!(type instanceof AnnotatedArrayType arrayType)) {
          return;
        }
        type = arrayType.getComponentType();
      }
      for (String declaredString : sameLenValues(type.getPrimaryAnnotations())) {
        try {
          JavaExpression declaredExpr =
              StringToJavaExpression.atFieldDecl(declaredString, fieldAccess.getField(), checker);
          if (!keepsMeaning(declaredExpr, fieldAccess, path)) {
            changed.add(declaredExpr.atFieldAccess(fieldAccess.getReceiver()).toString());
          }
        } catch (JavaExpressionParseException e) {
          // The type of `tree` contains an error string rather than an expression.
        }
      }
    }
  }

  /**
   * Returns true if {@code expr}, which was parsed from the standardized declared annotation of
   * {@code field}, might have been written as a reference to a different object than the one that
   * it denotes. A standardized annotation prints both {@code this} and {@code Outer.this} as
   * "this". So if a class {@code Inner} and its enclosing class {@code Outer} both have a field
   * {@code ref}, then "this.ref" in the annotation of a field of {@code Inner} might have been
   * written as {@code Outer.this.ref}. This method returns false if the source code of the
   * declaration is available and does not name an enclosing instance.
   *
   * @param expr an expression in the declared annotation of {@code field}, parsed at the
   *     declaration of {@code field}
   * @param field a field
   * @return true if {@code expr} might have been written as a reference to a different object
   */
  private boolean mightNameEnclosingInstance(JavaExpression expr, VariableElement field) {
    // The classes whose instances "this" might denote.
    List<TypeElement> classes = new ArrayList<>();
    TypeElement enclosing = ElementUtils.enclosingTypeElement(field);
    while (enclosing != null) {
      classes.add(enclosing);
      enclosing =
          ElementUtils.isStatic(enclosing)
              ? null
              : ElementUtils.strictEnclosingTypeElement(enclosing);
    }
    if (classes.size() <= 1) {
      return false;
    }
    if (declarationFromElement(field) instanceof VariableTree declTree
        && !getDependentTypesHelper().declarationMightNameEnclosingInstance(declTree)) {
      return false;
    }
    /* Sets {@code found} if the scanned expression contains an ambiguous reference. */
    class AmbiguousReferenceFinder extends JavaExpressionScanner<Void> {
      /* True if the scanned expression contains an ambiguous reference. */
      boolean found = false;

      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccessExpr, Void p) {
        JavaExpression receiver = fieldAccessExpr.getReceiver();
        if (!(receiver instanceof ThisReference || receiver instanceof SuperReference)) {
          return super.visitFieldAccess(fieldAccessExpr, p);
        }
        // The reference is unambiguous if only one of the classes has a field with this name.
        Name name = fieldAccessExpr.getField().getSimpleName();
        int classesWithField = 0;
        for (TypeElement classElement : classes) {
          for (VariableElement member :
              ElementFilter.fieldsIn(elements.getAllMembers(classElement))) {
            if (member.getSimpleName().contentEquals(name)) {
              classesWithField++;
              break;
            }
          }
        }
        if (classesWithField > 1) {
          found = true;
        }
        return null;
      }

      // `visitThisReference` and `visitSuperReference` are called only for a reference that is not
      // the receiver of a field access, such as the receiver of a method call.

      @Override
      protected Void visitThisReference(ThisReference thisExpr, Void p) {
        found = true;
        return null;
      }

      @Override
      protected Void visitSuperReference(SuperReference superExpr, Void p) {
        found = true;
        return null;
      }
    }
    AmbiguousReferenceFinder finder = new AmbiguousReferenceFinder();
    finder.scan(expr, null);
    return finder.found;
  }

  /**
   * Returns the expressions in the {@code @SameLen} annotation among {@code annos}, or the empty
   * list if there is none.
   *
   * @param annos annotations
   * @return the expressions in the {@code @SameLen} annotation among {@code annos}
   */
  private List<String> sameLenValues(AnnotationMirrorSet annos) {
    AnnotationMirror sameLenAnno = getAnnotationByClass(annos, SameLen.class);
    if (sameLenAnno == null) {
      return Collections.emptyList();
    }
    return AnnotationUtils.getElementValueArray(sameLenAnno, sameLenValueElement, String.class);
  }

  /**
   * Returns true if {@code sequence} is a field of the current object, as "this.f" is.
   *
   * @param sequence a Java expression for a sequence, such as "this.f"
   * @param currentPath the location at which to parse {@code sequence}
   * @return true if {@code sequence} is a field of the current object; false if it is not, or if it
   *     cannot be parsed
   */
  private boolean isFieldOfCurrentObject(String sequence, TreePath currentPath) {
    try {
      return parseJavaExpressionString(sequence, currentPath) instanceof FieldAccess fieldAccess
          && fieldAccess.getReceiver() instanceof ThisReference;
    } catch (JavaExpressionParseException e) {
      return false;
    }
  }

  /**
   * Returns the sequences in the {@code @SameLen} annotation that the store before {@code tree}
   * holds for {@code sequence}, or an empty list if the store holds none. Unlike {@link
   * #getAdaptedSameLens}, this does not use the declared type of {@code sequence}.
   *
   * @param sequence a Java expression for a sequence, such as "this.f"
   * @param tree the tree before which the store is examined
   * @param currentPath the location at which to parse {@code sequence}
   * @return the sequences in the {@code @SameLen} annotation that the store holds for {@code
   *     sequence}
   */
  private List<String> getSameLensInStore(String sequence, Tree tree, TreePath currentPath) {
    AnnotationMirror anno;
    try {
      anno = getAnnotationMirrorFromJavaExpressionString(sequence, tree, currentPath);
    } catch (JavaExpressionParseException e) {
      return Collections.emptyList();
    }
    if (anno == null || !areSameByClass(anno, SameLen.class)) {
      return Collections.emptyList();
    }
    return AnnotationUtils.getElementValueArray(anno, sameLenValueElement, String.class);
  }

  /**
   * Returns a test of whether two sequences have the same length before the reassignment {@code
   * reassignmentTree}. The test is symmetric, and it follows chains of {@code @SameLen} facts: it
   * returns true if the closures (see {@link #getSameLenClosure}) of the two sequences intersect.
   * The test caches the closures that it computes, so it should be used only for {@code
   * reassignmentTree}.
   *
   * @param reassignmentTree a reassignment
   * @param currentPath the path to {@code reassignmentTree}
   * @return a test of whether two sequences have the same length before {@code reassignmentTree}
   */
  public BiPredicate<String, String> sameLengthTest(
      ExpressionTree reassignmentTree, TreePath currentPath) {
    Map<String, Set<String>> closures = new HashMap<>();
    Function<String, Set<String>> closure =
        sequence ->
            closures.computeIfAbsent(
                sequence,
                s ->
                    getSameLenClosure(Collections.singletonList(s), reassignmentTree, currentPath));
    return (sequence1, sequence2) ->
        sequence1.equals(sequence2)
            || !Collections.disjoint(closure.apply(sequence1), closure.apply(sequence2));
  }

  /**
   * Returns a test of whether two expressions are the lengths of sequences that have the same
   * length. The test is false if either expression is not a length access, such as {@code a.length}
   * for an array {@code a}, {@code s.length()} for a string {@code s}, or a call of a method whose
   * return type is annotated as {@code @LengthOf("this")}. In particular, a field named {@code
   * length} is not a length access.
   *
   * @param haveSameLength a test of whether two sequences have the same length, such as the result
   *     of {@link #sameLengthTest}
   * @param currentPath the location at which to parse the expressions
   * @return a test of whether two expressions are the lengths of sequences that have the same
   *     length
   */
  public BiPredicate<String, String> equalLengthAccessTest(
      BiPredicate<String, String> haveSameLength, TreePath currentPath) {
    return (expression1, expression2) -> {
      String sequence1 = lengthAccessSequence(expression1, currentPath);
      if (sequence1 == null) {
        return false;
      }
      String sequence2 = lengthAccessSequence(expression2, currentPath);
      return sequence2 != null && haveSameLength.test(sequence1, sequence2);
    };
  }

  /**
   * Returns the sequence whose length {@code expression} accesses. For example, returns "a" for
   * "a.length" if {@code a} is an array, and for "a.length()" if {@code a} is a string.
   *
   * @param expression a Java expression
   * @param currentPath the location at which to parse {@code expression}
   * @return the sequence whose length {@code expression} accesses, or null if {@code expression} is
   *     not a length access
   */
  private @Nullable String lengthAccessSequence(String expression, TreePath currentPath) {
    JavaExpression expr;
    try {
      expr = parseJavaExpressionString(expression, currentPath);
    } catch (JavaExpressionParseException e) {
      return null;
    }
    if (expr instanceof FieldAccess fieldAccess) {
      JavaExpression receiver = fieldAccess.getReceiver();
      // The only field of an array is its length.
      return receiver.getType().getKind() == TypeKind.ARRAY ? receiver.toString() : null;
    } else if (expr instanceof MethodCall methodCall
        && imf.isLengthOfMethodInvocation(methodCall.getElement())) {
      return methodCall.getReceiver().toString();
    } else {
      return null;
    }
  }

  //
  // Creating @SameLen annotations
  //

  /**
   * Creates a @SameLen annotation whose values are the given strings.
   *
   * @param exprs the values for the @SameLen annotation. This must be an <em>ordered</em>
   *     collection such as a list or TreeSet in which the strings are in alphabetical order.
   * @return a @SameLen annotation whose values are the given strings
   */
  public AnnotationMirror createSameLen(Collection<String> exprs) {
    AnnotationBuilder builder = new AnnotationBuilder(processingEnv, SameLen.class);
    String[] exprArray = exprs.toArray(new String[0]);
    builder.setValue("value", exprArray);
    return builder.build();
  }

  /**
   * Generates a SameLen that includes each expression, as well as everything in {@code annos}, if
   * they are SameLen annotations.
   *
   * @param exprs a list of expressions representing arrays to be included in the combined
   *     annotation
   * @param annos a list of annotations
   * @return a combined SameLen annotation
   */
  public AnnotationMirror createCombinedSameLen(
      List<JavaExpression> exprs, List<AnnotationMirror> annos) {

    Set<String> strings = new TreeSet<>();
    for (JavaExpression expr : exprs) {
      if (mayAppearInSameLen(expr)) {
        strings.add(expr.toString());
      }
    }
    for (AnnotationMirror anno : annos) {
      if (areSameByClass(anno, SameLen.class)) {
        strings.addAll(
            AnnotationUtils.getElementValueArray(anno, sameLenValueElement, String.class));
      }
    }
    return createSameLen(strings);
  }
}
