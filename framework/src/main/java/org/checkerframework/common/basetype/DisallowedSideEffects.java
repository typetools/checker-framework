package org.checkerframework.common.basetype;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.tree.YieldTree;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.ArrayCreation;
import org.checkerframework.dataflow.expression.BinaryOperation;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.FormalParameter;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionConverter;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.UnaryOperation;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.dataflow.util.PurityChecker;
import org.checkerframework.dataflow.util.PurityKind;
import org.checkerframework.dataflow.util.PurityUtils;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.IPair;

/**
 * Scanner that collects the expressions a method side-effects, beyond those listed in its {@link
 * SideEffectsOnly} annotation, and reports an error for each one.
 *
 * <p>Clients use the static method {@link #checkSideEffectsOnly}.
 */
public class DisallowedSideEffects extends TreePathScanner<Void, Void> {

  /** Expressions the method side-effects that are not in its {@link SideEffectsOnly} annotation. */
  protected final List<IPair<Tree, JavaExpression>> disallowedSideEffects = new ArrayList<>(2);

  /**
   * List of expressions specified as annotation arguments in the {@link SideEffectsOnly} annotation
   * of the method being checked, with {@code super} replaced by {@code this} except where it is the
   * receiver of a method call, as in {@link #expressionFromTree}.
   *
   * <p>Each expression is {@linkplain #canonicalize canonicalized}.
   */
  protected final List<JavaExpression> sideEffectsOnlyExpressionsFromAnnotation;

  /**
   * The type of {@code this} in the code being checked: the class that contains it. {@link
   * #canonicalize} uses it to rewrite expressions.
   */
  protected final TypeMirror thisType;

  /**
   * True if a permitted {@code this} also permits modification of each enclosing instance, such as
   * {@code Outer.this}, and of everything reached through it. This is false while checking a
   * constructor: a caller of the constructor disregards the constructor's modifications of {@code
   * this}, which is a new object, but an enclosing instance existed before the call.
   */
  protected final boolean thisCoversEnclosingInstances;

  /**
   * The explicit {@code this(...)} or {@code super(...)} call of the constructor being checked, or
   * null if there is none or if the code being checked is not a constructor. See {@link
   * #superclassPartEnclosingInstances}.
   */
  private @Nullable MethodInvocationTree explicitConstructorCall;

  /**
   * A cache for {@link #canonicalize}: maps a method and the class of a call's receiver to the
   * method's {@linkplain #dispatchRepresentative representative}.
   */
  private final Map<IPair<ExecutableElement, TypeElement>, ExecutableElement> representatives =
      new HashMap<>();

  /**
   * The local variables that always hold {@code null} or an object that the method being checked
   * created. Modifying such an object is not a side effect that is visible to the caller.
   */
  protected final Set<VariableElement> freshLocals;

  /**
   * The local variables that always hold the value of an expression that the {@link
   * SideEffectsOnly} annotation permits to be side-effected, such as {@code List<T> list =
   * this.list;} when the annotation lists {@code this}. Assignments are the only aliasing that
   * checking of {@code @SideEffectsOnly} considers.
   */
  protected final List<LocalVariable> sideEffectsOnlyLocals;

  /**
   * While a constructor is checked, the local variables that might hold the object under
   * construction, because they are assigned {@code this}, another such local variable, or a method
   * call that {@linkplain #mightBeObjectUnderConstruction might return it}, as {@code alias} is in
   * {@code Inner alias = this;} and in {@code Inner alias = self();}; or because an enhanced {@code
   * for} loop might assign it that object, as in {@code for (Inner alias : new Inner[] {this})}.
   * Each is mapped to true if it is known to always hold that object (or {@code null}), and to
   * false if it might also hold another object.
   *
   * <p>Also contains, mapped to false, each other variable in which the constructor might store the
   * object under construction: a field, as in {@code self = this;}, a formal parameter, and a
   * variable that might hold the array, as in {@code cells[0] = this;}. A field is treated the same
   * no matter which object it is a field of.
   *
   * <p>Empty if the code being checked is not a constructor. See {@link
   * #resolveObjectUnderConstruction}.
   */
  private final Map<VariableElement, Boolean> objectUnderConstructionAliases;

  /**
   * The {@code new} expressions for objects, as opposed to arrays, whose values each local variable
   * in {@link #freshLocals} might hold. See {@link #enclosingInstancesOfFreshValue}.
   */
  private final Map<VariableElement, List<NewClassTree>> freshLocalCreations;

  /** The checker to use. */
  protected final BaseTypeChecker checker;

  /** True if "-AassumeSideEffectFree" or "-AassumePure" was passed on the command line. */
  protected final boolean assumeSideEffectFree;

  /** True if "-AassumePureGetters" was passed on the command line. */
  protected final boolean assumePureGetters;

  /**
   * Creates a new DisallowedSideEffects.
   *
   * @param sideEffectsOnlyExpressions the arguments/values of the {@link SideEffectsOnly}
   *     annotation of the method being checked
   * @param checkedCode the code being checked: the body of the method, plus the instance
   *     initializers if the method is a constructor
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param thisCoversEnclosingInstances true if a permitted {@code this} also permits modification
   *     of each enclosing instance; false if the code being checked is a constructor
   * @param checker the checker to use
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   */
  protected DisallowedSideEffects(
      List<JavaExpression> sideEffectsOnlyExpressions,
      List<? extends Tree> checkedCode,
      TypeMirror thisType,
      boolean thisCoversEnclosingInstances,
      BaseTypeChecker checker,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    this.sideEffectsOnlyExpressionsFromAnnotation =
        CollectionsP.mapList(
            seOnlyExpression ->
                canonicalize(
                    superToThisExceptCallReceivers(seOnlyExpression, thisType),
                    thisType,
                    checker.getTypeFactory(),
                    representatives),
            sideEffectsOnlyExpressions);
    this.thisType = thisType;
    this.thisCoversEnclosingInstances = thisCoversEnclosingInstances;
    this.checker = checker;
    LocalAssignmentScanner localAssignments = new LocalAssignmentScanner();
    for (Tree tree : checkedCode) {
      localAssignments.scan(tree, null);
    }
    this.freshLocals = freshLocals(localAssignments);
    this.freshLocalCreations = freshLocalCreations(localAssignments, freshLocals);
    // Use the expressions with `super` replaced by `this`, because `expressionFromTree` so rewrites
    // the values that are assigned to local variables.
    this.sideEffectsOnlyLocals =
        sideEffectsOnlyLocals(
            localAssignments,
            sideEffectsOnlyExpressionsFromAnnotation,
            checker.getTypeFactory(),
            thisType,
            thisCoversEnclosingInstances,
            representatives);
    this.objectUnderConstructionAliases =
        thisCoversEnclosingInstances
            ? Collections.emptyMap()
            : objectUnderConstructionAliases(localAssignments, thisType, checker.getTypeUtils());
    this.assumeSideEffectFree = assumeSideEffectFree;
    this.assumePureGetters = assumePureGetters;
  }

  /**
   * Returns the variables that might hold the object under construction, as described for {@link
   * #objectUnderConstructionAliases}.
   *
   * @param localAssignments the assignments in the constructor being checked
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param types the type utilities
   * @return each variable that might hold the object under construction, or an array that holds it,
   *     mapped to true if it is a local variable that is known to always hold that object or {@code
   *     null}
   */
  private static Map<VariableElement, Boolean> objectUnderConstructionAliases(
      LocalAssignmentScanner localAssignments, TypeMirror thisType, Types types) {
    // The values that each local variable is assigned, including those that an enhanced `for` loop
    // assigns to its variable.  A call on a loop variable is not permitted anyway, because the
    // variable is not in `sideEffectsOnlyLocals`, but the loop's body might copy the variable's
    // value to another variable.
    Map<VariableElement, List<JavaExpression>> values =
        possibleValues(localAssignments.assignedValues, thisType);
    for (Map.Entry<VariableElement, ExpressionTree> entry :
        localAssignments.iteratedExpressions.entrySet()) {
      VariableElement loopVariable = entry.getKey();
      addIteratedValues(
          entry.getValue(),
          loopVariable.asType(),
          values.computeIfAbsent(loopVariable, k -> new ArrayList<>(1)),
          thisType,
          types);
    }
    // The values that are stored in each field, formal parameter, and array.
    Map<VariableElement, List<JavaExpression>> storedValues =
        possibleValues(localAssignments.storedValues, thisType);
    // The subset of `storedValues` that are stored in arrays.
    Map<VariableElement, List<JavaExpression>> storedElementValues =
        possibleValues(localAssignments.storedElementValues, thisType);
    // The subset of `storedElementValues` that are stored in arrays that are elements of arrays.
    Map<VariableElement, List<JavaExpression>> storedNestedElementValues =
        possibleValues(localAssignments.storedNestedElementValues, thisType);
    // The rest of `storedValues`: the values that are assigned to the variable itself.
    Map<VariableElement, List<ExpressionTree>> directlyStoredTrees = new HashMap<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.storedValues.entrySet()) {
      List<ExpressionTree> trees = new ArrayList<>(entry.getValue());
      List<ExpressionTree> elementTrees = localAssignments.storedElementValues.get(entry.getKey());
      if (elementTrees != null) {
        // Two occurrences of the same expression in the source code are different trees.
        trees.removeAll(elementTrees);
      }
      directlyStoredTrees.put(entry.getKey(), trees);
    }
    Map<VariableElement, List<JavaExpression>> directlyStoredValues =
        possibleValues(directlyStoredTrees, thisType);
    // A least fixed point: the variables that might hold the object under construction.
    Set<VariableElement> mightHold = new HashSet<>(1);
    // The subset of `mightHold` through which the constructor might store the object into an array.
    // Such a store affects every array that the variable might refer to.  By contrast, a variable
    // that might hold the object only because of a value that is assigned to it, as `c` does after
    // `Inner[] c = flag ? a : b;` where only `b` holds the object, implies nothing about `a`.
    // That is so whether `c` is a local variable, a field, or a formal parameter.
    Set<VariableElement> storedThrough = new HashSet<>(1);
    // The subset of `storedThrough` through which the constructor might store the object into an
    // array that is an element of another array, as in `rows[0][0] = this`.  Only such a store
    // affects an array that is itself an element.  By contrast, `a[0] = this` implies nothing about
    // `p` after `a[1] = p`, even if the type of `p` is Object.
    Set<VariableElement> storedInNestedArray = new HashSet<>(1);
    boolean changed = true;
    while (changed) {
      changed = false;
      for (Map<VariableElement, List<JavaExpression>> assignments : List.of(values, storedValues)) {
        for (Map.Entry<VariableElement, List<JavaExpression>> entry : assignments.entrySet()) {
          if (!mightHold.contains(entry.getKey())
              && anyMightBeObjectUnderConstruction(entry.getValue(), thisType, mightHold, types)) {
            mightHold.add(entry.getKey());
            changed = true;
          }
        }
      }
      for (Map.Entry<VariableElement, List<JavaExpression>> entry :
          storedElementValues.entrySet()) {
        if (!storedThrough.contains(entry.getKey())
            && anyMightBeObjectUnderConstruction(entry.getValue(), thisType, mightHold, types)) {
          storedThrough.add(entry.getKey());
          changed = true;
        }
      }
      for (Map.Entry<VariableElement, List<JavaExpression>> entry :
          storedNestedElementValues.entrySet()) {
        if (!storedInNestedArray.contains(entry.getKey())
            && anyMightBeObjectUnderConstruction(entry.getValue(), thisType, mightHold, types)) {
          storedInNestedArray.add(entry.getKey());
          changed = true;
        }
      }
      for (Map<VariableElement, List<JavaExpression>> assignments :
          List.of(values, directlyStoredValues)) {
        for (Map.Entry<VariableElement, List<JavaExpression>> entry : assignments.entrySet()) {
          if (storedThrough.contains(entry.getKey())) {
            // The object might have been stored into any array that is assigned to the variable, so
            // every other variable that refers to the array might hold the object too.
            boolean inNestedArray = storedInNestedArray.contains(entry.getKey());
            for (JavaExpression value : entry.getValue()) {
              changed |=
                  addArrayVariables(
                      value, inNestedArray, storedThrough, storedInNestedArray, types);
            }
          }
        }
      }
      for (Map.Entry<VariableElement, List<JavaExpression>> entry :
          storedElementValues.entrySet()) {
        if (storedInNestedArray.contains(entry.getKey())) {
          // The object might have been stored into any array that is an element of the variable's
          // array.  The analysis does not distinguish the elements, nor how deeply the arrays are
          // nested.
          for (JavaExpression value : entry.getValue()) {
            changed |= addArrayVariables(value, true, storedThrough, storedInNestedArray, types);
          }
        }
      }
      changed |= mightHold.addAll(storedThrough);
    }
    // A greatest fixed point: the local variables that hold nothing else.  A method call might
    // return another object, so a local variable that is assigned one is not in the result.  Nor is
    // a variable in `otherwiseAssigned`, such as the variable of an enhanced `for` loop:  it might
    // hold any object.  Nor is a variable in `storedValues`:  a field or formal parameter might
    // hold another object at other times, and an array is not itself the object under construction.
    Set<VariableElement> alwaysHold = new HashSet<>(mightHold);
    alwaysHold.retainAll(values.keySet());
    alwaysHold.removeAll(localAssignments.otherwiseAssigned);
    alwaysHold.removeAll(storedValues.keySet());
    alwaysHold.removeIf(variable -> variable.asType().getKind() == TypeKind.ARRAY);
    changed = true;
    while (changed) {
      changed = false;
      for (Iterator<VariableElement> iter = alwaysHold.iterator(); iter.hasNext(); ) {
        List<JavaExpression> localValues = values.get(iter.next());
        assert localValues != null : "@AssumeAssertion(nullness): alwaysHold is a subset of keys";
        for (JavaExpression value : localValues) {
          if (!isObjectUnderConstruction(value, thisType, alwaysHold)) {
            iter.remove();
            changed = true;
            break;
          }
        }
      }
    }
    Map<VariableElement, Boolean> result = new HashMap<>(mightHold.size());
    for (VariableElement variable : mightHold) {
      result.put(variable, alwaysHold.contains(variable));
    }
    return result;
  }

  /**
   * Returns the expressions that the values assigned to each variable might evaluate to; see {@link
   * #addPossibleValues}.
   *
   * @param assignedTrees maps each variable to the values that are assigned to it
   * @param thisType the type of {@code this} in the code that contains the values
   * @return a map from each variable to the expressions that its values might evaluate to
   */
  private static Map<VariableElement, List<JavaExpression>> possibleValues(
      Map<VariableElement, List<ExpressionTree>> assignedTrees, TypeMirror thisType) {
    Map<VariableElement, List<JavaExpression>> result = new HashMap<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry : assignedTrees.entrySet()) {
      List<JavaExpression> variableValues = new ArrayList<>(entry.getValue().size());
      for (ExpressionTree value : entry.getValue()) {
        addPossibleValues(value, variableValues, thisType);
      }
      result.put(entry.getKey(), variableValues);
    }
    return result;
  }

  /**
   * Adds to {@code values} expressions that stand for the elements that an enhanced {@code for}
   * loop assigns to its variable. They are suitable only for {@link
   * #mightBeObjectUnderConstruction} and {@link #addArrayVariables}.
   *
   * <p>For a loop over an array, they are accesses to elements of the array, at an unknown index.
   *
   * <p>For a loop over an {@code Iterable}, no expression denotes an element. The elements are
   * treated like the result of a method call on the {@code Iterable}: if the type of the loop
   * variable is a supertype or a subtype of the class being constructed, an element might be the
   * {@code Iterable} itself or, if the {@code Iterable} is the result of a method call such as
   * {@code List.of(this)}, the receiver or an argument of that call. The contents of a collection
   * that a variable holds are not tracked, so a loop over {@code list} is not known to yield the
   * object under construction after {@code list.add(this)} or {@code List<Inner> list =
   * List.of(this)}.
   *
   * @param iterated the expression that the loop iterates over
   * @param variableType the type of the loop variable
   * @param values the list to which to add the expressions; is side-effected by this method
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param types the type utilities
   */
  private static void addIteratedValues(
      ExpressionTree iterated,
      TypeMirror variableType,
      List<JavaExpression> values,
      TypeMirror thisType,
      Types types) {
    List<JavaExpression> iteratedValues = new ArrayList<>(1);
    addPossibleValues(iterated, iteratedValues, thisType);
    if (TreeUtils.typeOf(iterated) instanceof ArrayType arrayType) {
      JavaExpression index = new Unknown(types.getPrimitiveType(TypeKind.INT));
      for (JavaExpression array : iteratedValues) {
        values.add(new ArrayAccess(arrayType.getComponentType(), array, index));
      }
    } else if (mightHoldInstanceOf(variableType, thisType, types)) {
      for (JavaExpression iterable : iteratedValues) {
        values.add(iterable);
        if (iterable instanceof MethodCall methodCall) {
          JavaExpression receiver = methodCall.getReceiver();
          values.add(receiver instanceof SuperReference ? new ThisReference(thisType) : receiver);
          values.addAll(methodCall.getArguments());
        }
      }
    }
  }

  /**
   * Returns true if the given type (or, for an array, its innermost component type) is a supertype
   * or a subtype of the given class, disregarding type arguments.
   *
   * @param type a type
   * @param classType the type of a class
   * @param types the type utilities
   * @return true if {@code type}, or its innermost component type, is a supertype or a subtype of
   *     {@code classType}
   */
  private static boolean mightHoldInstanceOf(TypeMirror type, TypeMirror classType, Types types) {
    TypeMirror innermostType =
        type instanceof ArrayType arrayType
            ? TypesUtils.getInnermostComponentType(arrayType)
            : type;
    TypeMirror erasedType = types.erasure(innermostType);
    TypeMirror erasedClassType = types.erasure(classType);
    return types.isSubtype(erasedClassType, erasedType)
        || types.isSubtype(erasedType, erasedClassType);
  }

  /**
   * Returns true if a variable of the given type might hold an array. That is so for an array type;
   * for {@code Object}, {@code Cloneable}, and {@code Serializable}, which are the supertypes of
   * every array type (JLS 4.10.3); and for a type variable, wildcard, or intersection type whose
   * erasure is one of those.
   *
   * @param type a type
   * @param types the type utilities
   * @return true if a variable of type {@code type} might hold an array
   */
  private static boolean mightHoldArray(TypeMirror type, Types types) {
    return switch (type.getKind()) {
      case ARRAY -> true;
      case DECLARED, TYPEVAR, WILDCARD, INTERSECTION ->
          // The component type is irrelevant.
          types.isSubtype(
              types.getArrayType(types.getPrimitiveType(TypeKind.INT)), types.erasure(type));
      default -> false;
    };
  }

  /**
   * Given an expression whose value might be an array into which the constructor stores the object
   * under construction, adds to {@code storedThrough} each local variable, formal parameter, and
   * field through which the expression obtains that array. Does nothing if the expression's value
   * {@linkplain #mightHoldArray cannot be} an array. For example, adds {@code a} for {@code a} and
   * for {@code a[0]}, and adds {@code f} for {@code x.f}. If {@code inNestedArray} is true, also
   * adds {@code a} for {@code new Inner[][] {a}}. Adds nothing for a method call.
   *
   * <p>Also adds a variable to {@code storedInNestedArray} if the object might be stored into an
   * array that is an element of the variable's array, as for {@code a[0]}.
   *
   * @param expr an expression
   * @param inNestedArray true if the object might be stored into an array that is an element of the
   *     value of {@code expr}; false if it is stored only into the value of {@code expr} itself
   * @param storedThrough the variables through which the constructor might store the object into an
   *     array; is side-effected by this method
   * @param storedInNestedArray the subset of {@code storedThrough} through which the constructor
   *     might store the object into an array that is an element of another array; is side-effected
   *     by this method
   * @param types the type utilities
   * @return true if {@code storedThrough} or {@code storedInNestedArray} changed
   */
  private static boolean addArrayVariables(
      JavaExpression expr,
      boolean inNestedArray,
      Set<VariableElement> storedThrough,
      Set<VariableElement> storedInNestedArray,
      Types types) {
    if (!mightHoldArray(expr.getType(), types)) {
      return false;
    }
    VariableElement variable = null;
    if (expr instanceof LocalVariable localVariable) {
      variable = localVariable.getElement();
    } else if (expr instanceof FieldAccess fieldAccess) {
      variable = fieldAccess.getField();
    }
    if (variable != null) {
      boolean variableChanged = storedThrough.add(variable);
      if (inNestedArray) {
        variableChanged |= storedInNestedArray.add(variable);
      }
      return variableChanged;
    }
    if (expr instanceof ArrayAccess arrayAccess) {
      // The value of `expr` is an element of the array.
      return addArrayVariables(
          arrayAccess.getArray(), true, storedThrough, storedInNestedArray, types);
    }
    List<JavaExpression> parts;
    if (expr instanceof ArrayCreation arrayCreation) {
      if (!inNestedArray) {
        // The object is stored into the new array, not into an array that is an element of it.
        return false;
      }
      parts = arrayCreation.getInitializers();
    } else if (expr instanceof UnknownAlternatives unknown) {
      parts = unknown.possibleValues;
    } else {
      return false;
    }
    boolean changed = false;
    for (JavaExpression part : parts) {
      changed |= addArrayVariables(part, inNestedArray, storedThrough, storedInNestedArray, types);
    }
    return changed;
  }

  /**
   * Returns true if the given expression is {@code this}, which in a constructor is the object
   * under construction, or one of the given local variables. The {@code this} of a local or
   * anonymous class that the constructor declares is a different object.
   *
   * @param expr an expression
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param aliases local variables that hold the object under construction
   * @return true if {@code expr} is {@code this} or one of {@code aliases}
   */
  private static boolean isObjectUnderConstruction(
      JavaExpression expr, TypeMirror thisType, Set<VariableElement> aliases) {
    if (expr instanceof ThisReference thisReference) {
      // This is false for the `this` of a local or anonymous class that the constructor declares,
      // whose type is that class.
      return denotesThis(thisReference, thisType);
    }
    return expr instanceof LocalVariable localVariable
        && aliases.contains(localVariable.getElement());
  }

  /**
   * Returns true if the given expression {@linkplain #isObjectUnderConstruction is the object under
   * construction}, is a method call that might return it, as {@code self()} does if its body is
   * {@code return this;}, is an expression such as {@code flag ? this : p} one of whose {@linkplain
   * UnknownAlternatives possible values} might be it, is a field in {@code aliases}, is a new array
   * that might hold it, as in {@code new Inner[] {this}}, or is an element of an array that might
   * hold it.
   *
   * <p>A method call might return the object under construction, or an array that holds it, if its
   * receiver or an argument might be that object and if its type (or, for an array, its innermost
   * component type) is a supertype or a subtype of the class being constructed. This is a
   * heuristic. It does not consider an object that the call reaches through a field, nor a call
   * whose type is an interface that only a subclass of the class being constructed implements.
   *
   * <p>An array is known to hold the object only through the variable that the constructor uses to
   * store it there, and through variables that are related to that variable by assignments. For
   * example, after {@code Inner[] b = a; b[0] = this;}, this method returns true for both {@code a}
   * and {@code b}. It does not relate {@code b} to an array that a method call returns, as in
   * {@code Inner[] b = getInners();}.
   *
   * @param expr an expression
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param aliases variables that might hold the object under construction or an array that holds
   *     it
   * @param types the type utilities
   * @return true if {@code expr} might evaluate to the object under construction or to an array
   *     that holds it
   */
  private static boolean mightBeObjectUnderConstruction(
      JavaExpression expr, TypeMirror thisType, Set<VariableElement> aliases, Types types) {
    if (expr instanceof UnknownAlternatives unknown) {
      return anyMightBeObjectUnderConstruction(unknown.possibleValues, thisType, aliases, types);
    }
    if (expr instanceof ArrayCreation arrayCreation) {
      return anyMightBeObjectUnderConstruction(
          arrayCreation.getInitializers(), thisType, aliases, types);
    }
    if (expr instanceof ArrayAccess arrayAccess) {
      return mightBeObjectUnderConstruction(arrayAccess.getArray(), thisType, aliases, types);
    }
    if (expr instanceof FieldAccess fieldAccess) {
      return aliases.contains(fieldAccess.getField());
    }
    if (!(expr instanceof MethodCall methodCall)) {
      return isObjectUnderConstruction(expr, thisType, aliases);
    }
    if (!mightHoldInstanceOf(methodCall.getType(), thisType, types)) {
      return false;
    }
    if (methodCall.getReceiver() instanceof SuperReference
        || mightBeObjectUnderConstruction(methodCall.getReceiver(), thisType, aliases, types)) {
      return true;
    }
    return anyMightBeObjectUnderConstruction(methodCall.getArguments(), thisType, aliases, types);
  }

  /**
   * Returns true if {@link #mightBeObjectUnderConstruction} returns true for any of the given
   * expressions.
   *
   * @param exprs expressions
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param aliases variables that might hold the object under construction or an array that holds
   *     it
   * @param types the type utilities
   * @return true if any of {@code exprs} might evaluate to the object under construction or to an
   *     array that holds it
   */
  private static boolean anyMightBeObjectUnderConstruction(
      List<JavaExpression> exprs, TypeMirror thisType, Set<VariableElement> aliases, Types types) {
    for (JavaExpression expr : exprs) {
      if (mightBeObjectUnderConstruction(expr, thisType, aliases, types)) {
        return true;
      }
    }
    return false;
  }

  /**
   * An unknown expression that evaluates to one of several known values, such as {@code flag ? this
   * : p}. No single {@link JavaExpression} denotes its value, so it is treated like any other
   * {@link Unknown}, except by {@link #mightBeObjectUnderConstruction}.
   */
  private static final class UnknownAlternatives extends Unknown {

    /**
     * The values that the expression might evaluate to, other than {@code null}; see {@link
     * #addPossibleValues}.
     */
    final List<JavaExpression> possibleValues;

    /**
     * Creates an UnknownAlternatives.
     *
     * @param tree the expression
     * @param possibleValues the values that the expression might evaluate to, other than {@code
     *     null}
     */
    UnknownAlternatives(ExpressionTree tree, List<JavaExpression> possibleValues) {
      super(tree);
      this.possibleValues = possibleValues;
    }

    @SuppressWarnings("unchecked") // generic cast
    @Override
    public <T extends JavaExpression> @Nullable T containedOfClass(Class<T> clazz) {
      // `containsUnknown()` must return true for this, but `Unknown` compares classes exactly.
      return clazz == Unknown.class ? (T) this : super.containedOfClass(clazz);
    }
  }

  /**
   * Returns the given receiver of a call, with a local variable that always holds the object under
   * construction replaced by {@code this}, as {@code alias} is after {@code Inner alias = this;}.
   *
   * <p>A call on the object under construction may modify its enclosing instances, which existed
   * before the call and which a constructor's implicit permission to modify {@code this} does not
   * cover. The checking of a call distinguishes such a receiver only if it is written as {@code
   * this}; see {@link #atCallSite}. So the alias is replaced. A local variable or a method call
   * that might evaluate to either the object under construction or another object is replaced by an
   * unknown expression if that object might have an enclosing instance: no single expression stands
   * for both objects, and the alias's permission to be modified does not extend to the enclosing
   * instance. {@link #receiverForEffect} uses the original receiver anyway for an effect that
   * reaches no enclosing instance.
   *
   * @param receiver the receiver of a call
   * @return the receiver, with an alias of the object under construction resolved
   */
  private JavaExpression resolveObjectUnderConstruction(JavaExpression receiver) {
    if (thisCoversEnclosingInstances
        || receiver instanceof ThisReference
        || !mightBeObjectUnderConstruction(
            receiver, thisType, objectUnderConstructionAliases.keySet(), checker.getTypeUtils())) {
      return receiver;
    }
    if (receiver instanceof LocalVariable localVariable
        && objectUnderConstructionAliases.getOrDefault(localVariable.getElement(), false)) {
      return new ThisReference(thisType);
    }
    for (TypeElement c = TypesUtils.getTypeElement(thisType);
        c != null;
        c = TypesUtils.getTypeElement(c.getSuperclass())) {
      if (c.getNestingKind() != NestingKind.TOP_LEVEL && !ElementUtils.isStatic(c)) {
        // The object under construction might have an enclosing instance.
        return new Unknown(receiver.getType(), receiver.toString());
      }
    }
    return receiver;
  }

  /**
   * Returns the receiver with which to viewpoint-adapt the given expression from a callee's {@link
   * SideEffectsOnly} annotation.
   *
   * <p>This is usually {@code resolvedReceiver}. But if {@link #resolveObjectUnderConstruction}
   * replaced a local variable or a method call that might evaluate to either the object under
   * construction or another object by an unknown expression, the original receiver is used for an
   * expression that reaches no enclosing instance, such as {@code this.count}: it denotes the
   * receiver, whichever object that is. The unknown expression is used for the callee's own {@code
   * this}, which covers the callee's enclosing instances, and for an expression that mentions an
   * enclosing instance, such as {@code Outer.this}.
   *
   * @param atDeclaration an expression written at the declaration of the callee, normalized by
   *     {@link #normalizeCalleeSideEffectsOnlyExpression}
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}
   * @param receiver the receiver of the call
   * @param resolvedReceiver the result of {@link #resolveObjectUnderConstruction} for {@code
   *     receiver}
   * @return the receiver with which to viewpoint-adapt {@code atDeclaration}
   */
  private static JavaExpression receiverForEffect(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      JavaExpression receiver,
      JavaExpression resolvedReceiver) {
    if (resolvedReceiver instanceof Unknown
        && !(atDeclaration instanceof ThisReference)
        && !mentionsEnclosingInstance(atDeclaration, calleeThisType)) {
      return receiver;
    }
    return resolvedReceiver;
  }

  /**
   * Issues warnings about side effects in {@code statement} beyond the {@code @SideEffectsOnly}
   * annotation.
   *
   * @param statement the statement to check; currently, at the only call site it is a method body
   * @param sideEffectsOnlyExpressions the values in the {@link SideEffectsOnly} annotation
   * @param checker the checker to use
   * @param methodTree the method that contains {@code statement}
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   */
  public static void checkSideEffectsOnly(
      TreePath statement,
      List<JavaExpression> sideEffectsOnlyExpressions,
      BaseTypeChecker checker,
      MethodTree methodTree,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    if (TreeUtils.isConstructor(methodTree)) {
      checkSideEffectsOnlyConstructor(
          statement,
          sideEffectsOnlyExpressions,
          checker,
          methodTree,
          assumeSideEffectFree,
          assumePureGetters);
    } else {
      checkSideEffectsOnly(
          statement,
          sideEffectsOnlyExpressions,
          checker,
          methodTree.getName(),
          assumeSideEffectFree,
          assumePureGetters);
    }
  }

  /**
   * Issues warnings about side effects in the given constructor beyond the {@code @SideEffectsOnly}
   * annotation.
   *
   * <p>{@code this} is treated as if it appeared in the annotation, whether or not it does. Also,
   * the code that runs before the constructor's body -- the superclass constructor and the
   * enclosing class's instance initializers -- is checked along with the body.
   *
   * @param statement the constructor body to check
   * @param sideEffectsOnlyExpressions the values in the {@link SideEffectsOnly} annotation
   * @param checker the checker to use
   * @param methodTree the constructor that contains {@code statement}
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   */
  private static void checkSideEffectsOnlyConstructor(
      TreePath statement,
      List<JavaExpression> sideEffectsOnlyExpressions,
      BaseTypeChecker checker,
      MethodTree methodTree,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    // A constructor implicitly side-effects the object under construction, which did not exist
    // before the call, so modifying it is not a side effect that is visible to the caller.  The
    // effect is the same as if the programmer had written `this` in the annotation, which is also
    // permitted.
    ExecutableElement constructorElt = TreeUtils.elementFromDeclaration(methodTree);
    assert constructorElt != null
        : "@AssumeAssertion(nullness): a constructor being visited has an element";
    List<JavaExpression> seOnlyExpressions = new ArrayList<>(sideEffectsOnlyExpressions);
    seOnlyExpressions.add(new ThisReference(constructorElt.getEnclosingElement().asType()));

    // Calling constructor c runs:
    // * the superclass's no-argument constructor, unless c contains a constructor call.
    // * the class's instance initializers, unless c delegates to another constructor of the same
    //   class
    // * its body
    // javac does not put the extra code in the constructor's AST until after the Checker Framework
    // has run, so check them here.
    MethodInvocationTree explicitCall = TreeUtils.getExplicitConstructorCall(methodTree);
    List<TreePath> initializers = TreePathUtil.getInstanceInitializersRunBy(methodTree, statement);

    List<Tree> checkedCodeTrees = new ArrayList<>(initializers.size() + 1);
    for (TreePath initializer : initializers) {
      checkedCodeTrees.add(initializer.getLeaf());
    }
    checkedCodeTrees.add(statement.getLeaf());
    DisallowedSideEffects scanner =
        new DisallowedSideEffects(
            seOnlyExpressions,
            checkedCodeTrees,
            constructorElt.getEnclosingElement().asType(),
            false,
            checker,
            assumeSideEffectFree,
            assumePureGetters);
    scanner.explicitConstructorCall = explicitCall;
    if (explicitCall == null) {
      scanner.checkImplicitSuperCall(methodTree, constructorElt);
    }
    for (TreePath initializer : initializers) {
      scanner.scan(initializer, null);
    }
    scanner.scan(statement, null);
    scanner.report(ElementUtils.getSimpleDescription(constructorElt));
  }

  /**
   * Checks the call to the superclass's no-argument constructor that the compiler inserts in a
   * constructor that contains no explicit {@code this(...)} or {@code super(...)} call, and records
   * any side effect of it that is beyond what the {@link SideEffectsOnly} annotation of the
   * constructor being checked permits.
   *
   * @param node the tree to report an error at
   * @param constructorElt the constructor being checked
   */
  protected void checkImplicitSuperCall(Tree node, ExecutableElement constructorElt) {
    TypeElement classElt = (TypeElement) constructorElt.getEnclosingElement();
    TypeMirror superclass = classElt.getSuperclass();
    if (superclass.getKind() != TypeKind.DECLARED) {
      // The class has no superclass, so it is `java.lang.Object`, and no call is inserted.
      return;
    }
    ElementKind classKind = classElt.getKind();
    if (classKind == ElementKind.ENUM || classKind == ElementKind.RECORD) {
      // The inserted call is to the constructor of `java.lang.Enum` or of `java.lang.Record`,
      // which modifies only the object under construction.
      return;
    }
    TypeElement superclassElt = (TypeElement) ((DeclaredType) superclass).asElement();
    ExecutableElement superConstructor = ElementUtils.getNoArgumentConstructor(superclassElt);
    if (superConstructor == null) {
      checker.reportErrorOnce(
          node, "purity.unknown.sideeffectsonly", TypesUtils.simpleTypeName(superclass));
      return;
    }
    // The receiver of the inserted call is the object under construction, which the constructor
    // being checked also writes as `this`.  `checkSideEffectsOnlyConstructor` has put `this` in the
    // permitted expressions, so what the superclass constructor does to the object under
    // construction is permitted, exactly as if the constructor's own body did it.
    checkImplicitCall(node, superConstructor, new ThisReference(classElt.asType()));
  }

  /**
   * Issues warnings about side effects beyond the given expressions, which come from a
   * {@code @SideEffectsOnly} annotation.
   *
   * <p>Unlike the other overload, this one does not treat the code as a constructor body: the
   * caller has already put every permitted expression in {@code sideEffectsOnlyExpressions}.
   *
   * @param statement the statement to check; a method body or the body of a lambda
   * @param sideEffectsOnlyExpressions the expressions that the code is permitted to side-effect,
   *     written in terms of the code being checked
   * @param checker the checker to use
   * @param methodName the name to use in diagnostics for the code being checked
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   */
  public static void checkSideEffectsOnly(
      TreePath statement,
      List<JavaExpression> sideEffectsOnlyExpressions,
      BaseTypeChecker checker,
      CharSequence methodName,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    ClassTree enclosingClass = TreePathUtil.enclosingClass(statement);
    assert enclosingClass != null : "@AssumeAssertion(nullness): checked code is in a class";
    TypeElement enclosingClassElt = TreeUtils.elementFromDeclaration(enclosingClass);
    assert enclosingClassElt != null
        : "@AssumeAssertion(nullness): a class being visited has an element";
    DisallowedSideEffects scanner =
        new DisallowedSideEffects(
            sideEffectsOnlyExpressions,
            Collections.singletonList(statement.getLeaf()),
            enclosingClassElt.asType(),
            true,
            checker,
            assumeSideEffectFree,
            assumePureGetters);
    scanner.scan(statement, null);
    scanner.report(methodName);
  }

  /**
   * Reports an error for each side effect that this scanner found and that the {@link
   * SideEffectsOnly} annotation does not permit.
   *
   * @param methodName the name to use in diagnostics for the code that was checked
   */
  protected void report(CharSequence methodName) {
    for (IPair<Tree, JavaExpression> s : disallowedSideEffects) {
      checker.reportErrorOnce(s.first, "purity.incorrect.sideeffectsonly", methodName, s.second);
    }
  }

  /**
   * Returns the JavaExpression for {@code tree}, rewritten by {@link
   * #superToThisExceptCallReceivers(JavaExpression, TypeMirror)}. The constructor rewrites the
   * expressions of the {@link SideEffectsOnly} annotation of the method being checked in the same
   * way, so that this class can compare them with the result.
   *
   * <p>The implicit receiver of an unqualified instance field, as in {@code counter}, or of an
   * unqualified call to an instance method is the innermost lexically enclosing instance of whose
   * class the field or method is a member (see {@link
   * LocalAssignmentScanner#implicitReceiverType}). For example, if a non-static class {@code Inner}
   * is nested in {@code Outer} and extends it, then within {@code Inner}, the result for {@code
   * counter}, where {@code Inner} inherits {@code counter} from {@code Outer}, is {@code
   * this.counter}; it is not {@code Outer.this.counter}. By contrast, {@link
   * JavaExpression#fromTree} gives the field a {@link ThisReference} whose type is the class that
   * declares the field, which cannot be distinguished from {@code Outer.this}. This method
   * determines the receiver for each field and call that is {@code tree} itself or is an array, an
   * index, a receiver, an argument, an operand of a unary or binary operator such as {@code +}, or
   * a dimension or element of a {@code new} expression for an array within it. For example, the
   * result for {@code pick(index + 1)} differs from the result for {@code pick(Outer.this.index +
   * 1)}.
   *
   * <p>A reference cast is removed from {@code tree} and from each such array, index, receiver,
   * argument, and operand, as in {@code (Node) o} or {@code ((Node) o).next}. A cast between
   * reference types does not change which object its operand denotes, so the result denotes the
   * same value as {@code tree} does if {@code tree} evaluates normally. ({@link
   * JavaExpression#fromTree} would make the cast an unknown expression.)
   *
   * <p>The result for a conditional expression, a {@code switch} expression, or an assignment
   * expression is an {@link UnknownAlternatives}, which records the values that the expression
   * might evaluate to.
   *
   * @param tree an expression tree
   * @param thisType the type of {@code this} in the code that contains {@code tree}
   * @return the JavaExpression for the tree, written in terms of {@code this} rather than {@code
   *     super} except where {@code super} is the receiver of a method call
   */
  protected static JavaExpression expressionFromTree(ExpressionTree tree, TypeMirror thisType) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (t instanceof ArrayAccessTree arrayAccess) {
      return new ArrayAccess(
          TreeUtils.typeOf(arrayAccess),
          expressionFromTree(arrayAccess.getExpression(), thisType),
          expressionFromTree(arrayAccess.getIndex(), thisType));
    }
    if (t instanceof MemberSelectTree memberSelect && isInstanceFieldAccess(memberSelect)) {
      ThisReference qualifiedSuper = qualifiedSuperAsThis(memberSelect.getExpression());
      return new FieldAccess(
          qualifiedSuper != null
              ? qualifiedSuper
              : expressionFromTree(memberSelect.getExpression(), thisType),
          TreeUtils.typeOf(memberSelect),
          (VariableElement) TreeUtils.elementFromUse(memberSelect));
    }
    if (t instanceof IdentifierTree identifier
        && !identifier.getName().contentEquals("this")
        && !identifier.getName().contentEquals("super")
        && TreeUtils.elementFromUse(identifier) instanceof VariableElement field
        && field.getKind() == ElementKind.FIELD
        && !ElementUtils.isStatic(field)) {
      TypeMirror receiverType = LocalAssignmentScanner.implicitReceiverType(field, thisType);
      if (receiverType != null) {
        return new FieldAccess(
            new ThisReference(receiverType), TreeUtils.typeOf(identifier), field);
      }
    }
    if (t instanceof MethodInvocationTree invocation) {
      // The call is built here, rather than by `JavaExpression.fromTree`, which would convert the
      // receiver and the arguments only for them to be converted again by this method.  For nested
      // calls, that would take time quadratic in the nesting depth.
      ExecutableElement method = TreeUtils.elementFromUse(invocation);
      ExpressionTree receiverTree = TreeUtils.getReceiverTree(invocation);
      JavaExpression receiver;
      if (ElementUtils.isStatic(method)) {
        // As in `JavaExpression.fromTree`, the receiver is the class that declares the method.
        TypeElement declaringClass = ElementUtils.enclosingTypeElement(method);
        assert declaringClass != null : "@AssumeAssertion(nullness): a method is in a class";
        receiver = new ClassName(declaringClass.asType());
      } else if (receiverTree instanceof IdentifierTree identifier
          && identifier.getName().contentEquals("super")) {
        // A `super` receiver is retained, because the call does not dispatch virtually.
        receiver = new SuperReference(thisType);
      } else if (receiverTree != null) {
        // Unlike `callSiteReceiver`, this does not replace a qualified `super`, as in
        // `Outer.super.m()`, because that call does not dispatch virtually either.
        receiver = expressionFromTree(receiverTree, thisType);
      } else {
        receiver = callSiteReceiver(invocation, method, thisType);
      }
      List<JavaExpression> arguments =
          CollectionsP.mapList(arg -> expressionFromTree(arg, thisType), invocation.getArguments());
      return new MethodCall(TreeUtils.typeOf(invocation), method, receiver, arguments);
    }
    if (t instanceof ConditionalExpressionTree
        || t instanceof SwitchExpressionTree
        || t instanceof AssignmentTree) {
      List<JavaExpression> possibleValues = new ArrayList<>(2);
      addPossibleValues(t, possibleValues, thisType);
      return new UnknownAlternatives(t, possibleValues);
    }
    // The operands of an operator are converted by this method, so that an implicit receiver in an
    // operand, as in `index + 1`, is determined as it is elsewhere.
    if (t instanceof BinaryTree binary) {
      return new BinaryOperation(
          TreeUtils.typeOf(binary),
          binary.getKind(),
          expressionFromTree(binary.getLeftOperand(), thisType),
          expressionFromTree(binary.getRightOperand(), thisType));
    }
    if (t instanceof UnaryTree unary) {
      JavaExpression operand = expressionFromTree(unary.getExpression(), thisType);
      TypeMirror type = TreeUtils.typeOf(unary);
      // As in `JavaExpression.fromTree`, a unary plus that does not change the type is omitted.
      if (unary.getKind() == Tree.Kind.UNARY_PLUS
          && type.getKind() == operand.getType().getKind()) {
        return operand;
      }
      return new UnaryOperation(type, unary.getKind(), operand);
    }
    // The dimensions and the elements are converted by this method, so that an implicit receiver in
    // one of them, as in `new Node[] {node}`, is determined as it is elsewhere.
    if (t instanceof NewArrayTree newArray) {
      List<@Nullable JavaExpression> dimensions = new ArrayList<>(1);
      if (newArray.getDimensions() != null) {
        for (ExpressionTree dimension : newArray.getDimensions()) {
          dimensions.add(expressionFromTree(dimension, thisType));
        }
      }
      List<JavaExpression> initializers = new ArrayList<>(1);
      if (newArray.getInitializers() != null) {
        for (ExpressionTree initializer : newArray.getInitializers()) {
          initializers.add(expressionFromTree(initializer, thisType));
        }
      }
      return new ArrayCreation(TreeUtils.typeOf(newArray), dimensions, initializers);
    }
    return superToThisExceptCallReceivers(JavaExpression.fromTree(t), thisType);
  }

  /**
   * If the given tree is a qualified {@code super}, as in {@code Outer.super}, and it is the
   * receiver of a field access or a method call, returns the object that it denotes: {@code
   * Outer.this}. If the qualifier is an interface, as in {@code Iface.super}, that object is {@code
   * this}. Otherwise, returns null.
   *
   * <p>{@code Outer.super.f} is the field {@code f} of the lexically enclosing instance {@code
   * Outer.this}, accessed as a member of the superclass of {@code Outer} (JLS 15.11.2). Do not use
   * this to represent the value of a method call: {@code Outer.super.m()} does not dispatch
   * virtually, so its value might differ from that of {@code Outer.this.m()}. {@link
   * #callSiteReceiver} uses this to determine which object a method call might modify.
   *
   * @param receiverTree the receiver of a field access or a method call
   * @return {@code Outer.this} if {@code receiverTree} is {@code Outer.super}, or null
   */
  private static @Nullable ThisReference qualifiedSuperAsThis(ExpressionTree receiverTree) {
    if (TreeUtils.withoutParens(receiverTree) instanceof MemberSelectTree qualifiedSuper
        && qualifiedSuper.getIdentifier().contentEquals("super")) {
      return new ThisReference(TreeUtils.typeOf(qualifiedSuper.getExpression()));
    }
    return null;
  }

  /**
   * Returns {@code expr} rewritten by {@link JavaExpression#superToThisExceptCallReceivers}, with
   * each {@link ThisReference} that replaces an unqualified {@code super} given the type {@code
   * thisType}.
   *
   * <p>An unqualified {@code super} denotes the current instance, but its type is the superclass.
   * {@link JavaExpression#superToThisExceptCallReceivers} gives the resulting {@link ThisReference}
   * that type, so if a non-static class {@code Inner} is nested in {@code Outer} and extends it,
   * then {@link #sameInstance} cannot distinguish the result for {@code super} from {@code
   * Outer.this}. For example, the result for {@code super.counter} is {@code this.counter}, where
   * {@code this} has type {@code Inner}, and it does not denote the same location as {@code
   * Outer.this.counter}.
   *
   * @param expr an expression
   * @param thisType the type of {@code this} in the code that contains {@code expr}
   * @return the expression, with every use of {@code super} other than as the receiver of a method
   *     call replaced by {@code this} of type {@code thisType}
   */
  public static JavaExpression superToThisExceptCallReceivers(
      JavaExpression expr, TypeMirror thisType) {
    if (!expr.containsOfClass(SuperReference.class)) {
      return expr;
    }
    JavaExpression retyped =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitSuperReference(SuperReference superExpr, Void unused) {
            return new SuperReference(thisType);
          }
        }.convert(expr);
    return JavaExpression.superToThisExceptCallReceivers(retyped);
  }

  /**
   * Returns {@code atDeclaration} rewritten by {@link
   * JavaExpression#superToThisExceptCallReceivers}, so that a field access through the callee's
   * {@code super}, such as {@code super.f}, is viewpoint-adapted along with the callee's {@code
   * this}; or returns null, after reporting {@code purity.unknown.sideeffectsonly}, if the result
   * still contains {@code super}.
   *
   * <p>The result contains {@code super} only as the receiver of a call such as {@code super.m()},
   * which invokes the callee's superclass's {@code m} directly. No expression at the call site
   * denotes its result.
   *
   * @param atDeclaration an expression written in the {@link SideEffectsOnly} annotation of {@code
   *     invokedElem}, or of a method that {@code invokedElem} inherits it from
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}: the class that
   *     declares the annotated method
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @return the rewritten expression, or null if it cannot be viewpoint-adapted
   */
  protected @Nullable JavaExpression normalizeCalleeSideEffectsOnlyExpression(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      Tree node,
      ExecutableElement invokedElem) {
    JavaExpression result = superToThisExceptCallReceivers(atDeclaration, calleeThisType);
    if (result.containsOfClass(SuperReference.class)) {
      checker.reportError(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return null;
    }
    return result;
  }

  // A `this(...)` or `super(...)` call is a MethodInvocationTree, so `visitMethodInvocation`
  // handles it.  A `new` expression is handled by `visitNewClass`.
  @Override
  public Void visitMethodInvocation(MethodInvocationTree node, Void aVoid) {
    checkMethodInvocation(node);
    return super.visitMethodInvocation(node, aVoid);
  }

  /**
   * Records the disallowed side effects of the given method invocation, and reports an error if the
   * callee has no side-effect annotation. Does not scan the subtrees of the invocation.
   *
   * @param node a method invocation
   */
  protected void checkMethodInvocation(MethodInvocationTree node) {
    ExecutableElement invokedElem = TreeUtils.elementFromUse(node);
    if (invokedElem == null || TreeUtils.isEnumSuperCall(node)) {
      return;
    }
    if (modifiesNothing(invokedElem)) {
      return;
    }
    AnnotatedTypeFactory atypeFactory = checker.getTypeFactory();
    if (PurityChecker.functionalParameterCallPurity(
            atypeFactory,
            TreeUtils.getReceiverTree(node),
            invokedElem,
            TreePathUtil.enclosingMethod(getCurrentPath()),
            atypeFactory.getProcessingEnv())
        .contains(PurityKind.SIDE_EFFECT_FREE)) {
      // The call runs code that every caller of the enclosing method was required to check.
      return;
    }
    // The callee might inherit its `@SideEffectsOnly` annotation rather than declare it, and
    // `@SideEffectsOnly` is not inherited as an annotation, so `getDeclAnnotation` would not find
    // it; see `AnnotatedTypeFactory.getSideEffectsOnlyExpressionMap`.
    Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
        atypeFactory.getSideEffectsOnlyExpressionMap(invokedElem);
    if (seOnlyExpressionStrings == null) {
      // The callee has no side-effect annotation, so it might modify arbitrary state.
      checker.reportErrorOnce(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return;
    }

    // The callee modifies at most the expressions listed in its own `@SideEffectsOnly` annotation.
    for (JavaExpression expr :
        calleeSideEffectedExpressions(node, invokedElem, seOnlyExpressionStrings)) {
      if (isDisallowedSideEffectedExpression(expr)) {
        disallowedSideEffects.add(IPair.of(node, expr));
      }
    }
  }

  /**
   * Returns true if the given method promises to modify nothing that existed before it was called.
   *
   * @param elt a method or constructor
   * @return true if the given method modifies nothing
   */
  protected boolean modifiesNothing(ExecutableElement elt) {
    if (assumeSideEffectFree || (assumePureGetters && ElementUtils.isGetter(elt))) {
      // The user asked that the method be assumed to modify nothing.
      return true;
    }
    return PurityUtils.isSideEffectFree(checker.getTypeFactory(), elt);
  }

  /**
   * Returns the expressions that the invoked method is permitted to side-effect: the
   * arguments/elements of its {@link SideEffectsOnly} annotation, viewpoint-adapted to the given
   * call site.
   *
   * <p>An expression that denotes an object that {@linkplain #isNewObjectTree the call site
   * allocates} is omitted from the result, but the enclosing instances of such an object, or of an
   * object that a local variable in {@link #freshLocals} holds, are included; see {@link
   * #enclosingInstancesOfFreshValue}. If the receiver is such an object, an expression that names
   * an enclosing instance of the callee's class, such as {@code Outer.this}, is written in terms of
   * the enclosing instance that the object's creation determined; see {@link #atFreshReceiver}.
   *
   * @param node a call to a method to which a {@link SideEffectsOnly} annotation applies
   * @param invokedElem the invoked method
   * @param seOnlyExpressionStrings the {@link SideEffectsOnly} expressions that apply to {@code
   *     invokedElem}, indexed by the method whose declaration contains them
   * @return the expressions that the invoked method side-effects, viewpoint-adapted to {@code node}
   */
  protected List<JavaExpression> calleeSideEffectedExpressions(
      MethodInvocationTree node,
      ExecutableElement invokedElem,
      Map<ExecutableElement, List<String>> seOnlyExpressionStrings) {
    List<JavaExpression> result = new ArrayList<>(seOnlyExpressionStrings.size());
    // The receiver and arguments are normalized as `expressionFromTree` normalizes the caller's own
    // expressions.  At a call of the form `super.m()`, the receiver `super` becomes `this`, which
    // denotes the same object; every call on the callee's `this` dispatches virtually, and so does
    // the corresponding call on the caller's `this`.  A call such as `super.pick()` that the caller
    // writes in an argument keeps its `super`, because it dispatches directly.
    // (`normalizeCalleeSideEffectsOnlyExpression` rejects any `super` that the callee's annotation
    // itself contains.)
    //
    // The receiver and arguments are converted on first use, so that a call none of whose
    // expressions survives the new-object check below does no conversion.  Converting them
    // recurses into nested calls, and this method is called for each of those calls too.
    JavaExpression unresolvedReceiver = null;
    JavaExpression receiver = null;
    List<JavaExpression> arguments = null;
    // At a `this(...)` or `super(...)` call, the callee's own `this` is the object under
    // construction, not the qualifier of a qualified superclass constructor invocation such as
    // `(host.new Owner()).super()`.  The qualifier is the enclosing instance of the superclass
    // part, which `atCallSite` handles.
    ExpressionTree receiverTree =
        invokedElem.getKind() == ElementKind.CONSTRUCTOR ? null : TreeUtils.getReceiverTree(node);
    for (Map.Entry<ExecutableElement, List<String>> entry : seOnlyExpressionStrings.entrySet()) {
      // The method whose `@SideEffectsOnly` annotation contains the expressions.  It is the
      // invoked method, unless the invoked method inherits the annotation.
      ExecutableElement declaringMethod = entry.getKey();
      TypeMirror calleeThisType = declaringMethod.getEnclosingElement().asType();
      for (String exprString : entry.getValue()) {
        JavaExpression atDeclaration;
        try {
          // An expression is parsed in the scope of the method that declares it, which is not
          // necessarily the scope of `invokedElem`.
          atDeclaration = StringToJavaExpression.atMethodDecl(exprString, declaringMethod, checker);
        } catch (JavaExpressionParseException ex) {
          checker.reportErrorOnce(
              node,
              "purity.unparseable.sideeffectsonly",
              exprString,
              ElementUtils.getSimpleDescription(invokedElem));
          // If an expression cannot be parsed at the call site, the checker cannot tell what the
          // callee modifies.  The error above informs the user; report no further side effect for
          // this call, because none can be determined.
          return Collections.emptyList();
        }
        atDeclaration =
            normalizeCalleeSideEffectsOnlyExpression(
                atDeclaration, calleeThisType, node, invokedElem);
        if (atDeclaration == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        NewClassTree newQualifier = newQualifierOfSuperCall(atDeclaration, node, invokedElem);
        if (newQualifier != null) {
          // The expression is the enclosing instance of the superclass part, which the call site
          // creates, as in `(new Owner()).super()`.  No caller can observe a modification of it.
          // An expression that is reached through it, such as `Owner.this.f`, gets no such
          // exemption, nor do the enclosing instances of the new object.
          List<JavaExpression> farther =
              enclosingInstancesOfCreatedObject(newQualifier, false, node, invokedElem);
          if (farther == null) {
            // The error has been reported.
            return Collections.emptyList();
          }
          result.addAll(farther);
          continue;
        }
        ExpressionTree denotedTree =
            callSiteTree(
                atDeclaration, calleeThisType, invokedElem, receiverTree, node.getArguments());
        if (denotedTree != null && isNewObjectTree(denotedTree)) {
          // The expression denotes an object that this call site allocates, so no caller can
          // observe a modification of it.  The callee may still modify the object's enclosing
          // instances.
          List<JavaExpression> enclosing =
              enclosingInstancesOfFreshValue(denotedTree, null, node, invokedElem);
          if (enclosing == null) {
            // The error has been reported.
            return Collections.emptyList();
          }
          result.addAll(enclosing);
          continue;
        }
        if (unresolvedReceiver == null || receiver == null || arguments == null) {
          unresolvedReceiver = callSiteReceiver(node, invokedElem, thisType);
          receiver = resolveObjectUnderConstruction(unresolvedReceiver);
          arguments = argumentsFromTrees(invokedElem, node, node.getArguments());
        }
        if (mentionsEnclosingInstance(atDeclaration, calleeThisType)) {
          // The receiver might be an object that the code being checked created, as in
          // `new Inner().bumpOuter()`.  Its enclosing instance is determined by its creation.
          List<NewClassTree> creations = freshReceiverCreations(receiverTree, receiver, node);
          if (creations != null) {
            List<JavaExpression> enclosing =
                atFreshReceiver(
                    atDeclaration,
                    calleeThisType,
                    creations,
                    !(receiverTree != null && isNewObjectTree(receiverTree)),
                    arguments,
                    node,
                    invokedElem);
            if (enclosing == null) {
              // The error has been reported.
              return Collections.emptyList();
            }
            result.addAll(enclosing);
            continue;
          }
        }
        JavaExpression atCallSite =
            atCallSite(
                atDeclaration,
                calleeThisType,
                receiverForEffect(atDeclaration, calleeThisType, unresolvedReceiver, receiver),
                arguments,
                node,
                invokedElem);
        if (atCallSite == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        result.add(atCallSite);
        List<JavaExpression> enclosing =
            enclosingInstancesAtObjectUnderConstruction(
                atDeclaration, calleeThisType, receiver, arguments, node, invokedElem);
        if (enclosing == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        result.addAll(enclosing);
        enclosing = enclosingInstancesOfFreshValue(denotedTree, atCallSite, node, invokedElem);
        if (enclosing == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        result.addAll(enclosing);
      }
    }
    return result;
  }

  /**
   * Returns the {@code new} expression that is the qualifier of the given superclass constructor
   * invocation, as in {@code (new Owner()).super()}, if the given expression denotes the qualifier:
   * the immediately enclosing instance, such as {@code Owner.this}, of the superclass. Otherwise,
   * returns null.
   *
   * @param atDeclaration an expression written at the declaration of the callee
   * @param node a method invocation, or a {@code this(...)} or {@code super(...)} call
   * @param invokedElem the invoked method or constructor
   * @return the {@code new} expression whose value {@code atDeclaration} denotes, or null
   */
  private static @Nullable NewClassTree newQualifierOfSuperCall(
      JavaExpression atDeclaration, MethodInvocationTree node, ExecutableElement invokedElem) {
    if (atDeclaration instanceof ThisReference enclosing
        && invokedElem.getKind() == ElementKind.CONSTRUCTOR
        && node.getMethodSelect() instanceof MemberSelectTree methodSelect
        && TreeUtils.withoutParensOrReferenceCasts(methodSelect.getExpression())
            instanceof NewClassTree qualifier
        && invokedElem.getEnclosingElement() instanceof TypeElement superclass
        && superclass.getEnclosingElement() instanceof TypeElement immediatelyEnclosingClass
        && isSameClass(enclosing.getType(), immediatelyEnclosingClass.asType())) {
      return qualifier;
    }
    return null;
  }

  /**
   * Returns the enclosing instances, such as {@code Outer.this}, that a callee's {@link
   * SideEffectsOnly} expression implicitly permits the callee to modify, written at the call site,
   * if the expression denotes the object under construction at the call site; otherwise, returns an
   * empty list. Returns null, after reporting {@code purity.unknown.sideeffectsonly}, if one of
   * them cannot be written at the call site.
   *
   * <p>A method whose annotation lists {@code this} may modify each enclosing instance of its
   * class, because an enclosing instance is reached through {@code this}; see {@link
   * #containsAsReceiverSameInstances}. When a constructor calls such a method on the object under
   * construction, as in {@code bump()} or {@code this.bump()}, the receiver is permitted to be
   * modified, but its enclosing instances are not: they existed before the call. So each enclosing
   * instance must be checked separately. Likewise, a method whose annotation lists a formal
   * parameter may modify the enclosing instances of the object that the parameter denotes, so they
   * are checked if the corresponding argument is the object under construction, as in {@code
   * edit(this)} or {@code new Editor(this)}, or is a local variable that might hold it.
   *
   * <p>The callee's annotation might be declared in a supertype, such as a top-level interface,
   * whose {@code this} has no enclosing instance. The method that runs is that of the object under
   * construction, whose {@code this} covers the enclosing instances of the class being constructed.
   * Those are written in the constructor as they are in the callee's class. So are the enclosing
   * instances of the superclass parts of the object under construction, if they can be written in
   * the constructor; see {@link #superclassPartEnclosingInstances}. Those include the enclosing
   * instances of the class that declares the callee or that is the type of the formal parameter,
   * unless the call site casts {@code this} to a class that is not a supertype of the class being
   * constructed.
   *
   * <p>A call such as {@code super.bump()} is not an exception, even if the superclass has no
   * enclosing instance. The superclass's {@code bump} may call a method on {@code this} that the
   * class being constructed overrides, and the override may modify an enclosing instance.
   *
   * <p>The callee's class might be a member, local, or anonymous class; a class that is declared in
   * a static context has no enclosing instance. The result is empty if the code being checked is
   * not a constructor, if {@code atDeclaration} is none of the callee's own {@code this}, a formal
   * parameter, and an element of an array that the call site creates for a varargs formal
   * parameter, if {@code atDeclaration} is the callee's own {@code this} and the callee is a
   * constructor, or if the receiver or the argument that it denotes is neither the object under
   * construction nor an array that the call site creates to hold it.
   *
   * @param atDeclaration an expression written at the declaration of the callee, normalized by
   *     {@link #normalizeCalleeSideEffectsOnlyExpression}
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}
   * @param receiver the receiver of the call
   * @param arguments the arguments of the call
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor
   * @return the enclosing instances that the callee might modify and that must be checked
   *     separately, or null if one of them cannot be written at the call site
   */
  private @Nullable List<JavaExpression> enclosingInstancesAtObjectUnderConstruction(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      JavaExpression receiver,
      List<JavaExpression> arguments,
      Tree node,
      ExecutableElement invokedElem) {
    if (thisCoversEnclosingInstances) {
      return Collections.emptyList();
    }
    // The object at the call site that `atDeclaration` denotes in its entirety, and the declared
    // type of `atDeclaration` in the callee.
    JavaExpression denoted;
    TypeMirror declaredType;
    boolean isReceiver;
    if (atDeclaration instanceof ThisReference calleeThis
        && !isPossiblyEnclosingInstance(calleeThis.getType(), calleeThisType)) {
      if (invokedElem.getKind() == ElementKind.CONSTRUCTOR) {
        // The callee's own `this` is the object that the callee constructs.  At a `this(...)` or
        // `super(...)` call, that is the object under construction, whose enclosing instances are
        // handled by `atCallSite`; at a `new` expression, it is a new object.
        return Collections.emptyList();
      }
      denoted = receiver;
      declaredType = calleeThisType;
      isReceiver = true;
    } else if (atDeclaration instanceof FormalParameter formalParameter
        // `FormalParameter.getIndex` is 1-based.
        && formalParameter.getIndex() <= arguments.size()) {
      // A callee may modify the enclosing instances of an object that a formal parameter denotes,
      // as a callee may modify those of its receiver.  For example, `edit(this)`, where `edit` is
      // annotated `@SideEffectsOnly("#1")`, may modify `Outer.this`.
      denoted = arguments.get(formalParameter.getIndex() - 1);
      declaredType = formalParameter.getType();
      isReceiver = false;
    } else if (atDeclaration instanceof ArrayAccess) {
      // The expression might denote an argument that the call site puts in a new array, as `#1[0]`
      // does at the call `editFirst(this)`, where `editFirst` has a varargs formal parameter.
      denoted =
          replaceThisAndParameters(
              atDeclaration, calleeThisType, receiver, UnaryOperator.identity(), arguments);
      declaredType = atDeclaration.getType();
      isReceiver = false;
    } else {
      return Collections.emptyList();
    }
    // A callee that may modify an array may also modify the objects in it, as `editAll` may at the
    // call `editAll(new Inner[] {this})` or, if its formal parameter is a varargs parameter, at the
    // call `editAll(this)`.
    if (declaredType instanceof ArrayType declaredArrayType) {
      declaredType = TypesUtils.getInnermostComponentType(declaredArrayType);
    }
    if (!isReceiver
        && mightBeObjectUnderConstruction(
            denoted, thisType, objectUnderConstructionAliases.keySet(), checker.getTypeUtils())) {
      // The argument might be the object under construction, as in `Inner alias = this;
      // edit(alias);` or `edit(self())`, or might be an array that holds it.  If the argument might
      // also be another object, the enclosing instances of that object need no separate check:
      // they
      // are reached through the expression that permits modification of that object.
      denoted = new ThisReference(thisType);
    }
    if (!(denoted instanceof ThisReference denotedThis)
        || isPossiblyEnclosingInstance(denotedThis.getType(), thisType)) {
      return Collections.emptyList();
    }
    List<JavaExpression> result = new ArrayList<>(1);
    List<TypeMirror> ownEnclosingTypes = new ArrayList<>(1);
    addEnclosingInstanceTypes(thisType, ownEnclosingTypes);
    for (TypeMirror enclosingType : ownEnclosingTypes) {
      result.add(new ThisReference(enclosingType));
    }
    // The object under construction also has the enclosing instances of its superclass parts,
    // which `this` covers too.
    List<JavaExpression> superclassEnclosing = superclassPartEnclosingInstances();
    if (superclassEnclosing == null) {
      checker.reportErrorOnce(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return null;
    }
    result.addAll(superclassEnclosing);
    TypeElement declaredClass = TypesUtils.getTypeElement(declaredType);
    TypeElement thisClass = TypesUtils.getTypeElement(thisType);
    if (declaredClass != null
        && thisClass != null
        && isSubclassOrSame(thisClass, declaredClass, new HashSet<>(4))) {
      // `result` already contains the enclosing instances of the `declaredClass` part of the object
      // under construction.
      return result;
    }
    // The declared type is not a supertype of the class being constructed, as when the call site
    // casts `this`, in `edit((Sub) this)` or `((Sub) this).m()`.
    if (!isReceiver) {
      // If the formal parameter's class has enclosing instances, they cannot be written here.
      List<TypeMirror> parameterEnclosingTypes = new ArrayList<>(0);
      addEnclosingInstanceTypes(declaredType, parameterEnclosingTypes);
      if (!parameterEnclosingTypes.isEmpty()) {
        checker.reportErrorOnce(
            node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
        return null;
      }
    } else {
      List<TypeMirror> calleeEnclosingTypes = new ArrayList<>(1);
      addEnclosingInstanceTypes(calleeThisType, calleeEnclosingTypes);
      for (TypeMirror enclosingType : calleeEnclosingTypes) {
        JavaExpression enclosingAtCallSite =
            atCallSite(
                new ThisReference(enclosingType),
                calleeThisType,
                receiver,
                arguments,
                node,
                invokedElem);
        if (enclosingAtCallSite == null) {
          // The error has been reported.
          return null;
        }
        result.add(enclosingAtCallSite);
      }
    }
    return result;
  }

  /**
   * Returns the enclosing instances of the superclass parts of the object under construction,
   * written in the constructor being checked, or null if one of them cannot be written there.
   *
   * <p>For example, if a top-level class {@code Child} extends {@code Owner.Parent}, which is an
   * inner class, then the constructor {@code Child(Owner owner) { owner.super(); ... }} gives the
   * {@code Parent} part of the object under construction the enclosing instance {@code owner}. A
   * method of {@code Child} that is annotated {@code @SideEffectsOnly("this")} may modify it.
   *
   * <p>The enclosing instances of the direct superclass are determined by the superclass
   * constructor invocation of the constructor being checked; see {@link
   * #enclosingInstanceAtSuperCall}. Each must denote the same object throughout the constructor. If
   * the constructor instead delegates to another constructor by {@code this(...)}, or if a farther
   * superclass has an enclosing instance, then they cannot be written in the constructor.
   *
   * @return the enclosing instances of the superclass parts of the object under construction, or
   *     null if one cannot be written in the constructor being checked
   */
  private @Nullable List<JavaExpression> superclassPartEnclosingInstances() {
    TypeElement thisClass = TypesUtils.getTypeElement(thisType);
    if (thisClass == null || !(thisClass.getSuperclass() instanceof DeclaredType superclass)) {
      return Collections.emptyList();
    }
    TypeMirror fartherSuperclass = ((TypeElement) superclass.asElement()).getSuperclass();
    if (hasEnclosingInstance(fartherSuperclass)) {
      return null;
    }
    List<TypeMirror> superclassEnclosingTypes = new ArrayList<>(0);
    addEnclosingInstanceTypes(superclass, superclassEnclosingTypes);
    if (superclassEnclosingTypes.isEmpty()) {
      return Collections.emptyList();
    }
    if (explicitConstructorCall != null
        && TreeUtils.isThisConstructorCall(explicitConstructorCall)) {
      return null;
    }
    List<JavaExpression> result = new ArrayList<>(superclassEnclosingTypes.size());
    for (TypeMirror enclosingType : superclassEnclosingTypes) {
      ThisReference enclosing = new ThisReference(enclosingType);
      UnaryOperator<JavaExpression> enclosingInstance =
          enclosingInstanceAtSuperCall(enclosing, explicitConstructorCall, superclass);
      JavaExpression inConstructor =
          enclosingInstance == null ? null : enclosingInstance.apply(enclosing);
      if (inConstructor == null || !denotesSameObjectThroughout(inConstructor)) {
        return null;
      }
      result.add(inConstructor);
    }
    return result;
  }

  /**
   * Adds to {@code result} the types of the enclosing instances of an object of the given class,
   * innermost first, other than those that {@code result} already contains.
   *
   * @param classType the type of a class
   * @param result the list to add to
   */
  private void addEnclosingInstanceTypes(TypeMirror classType, List<TypeMirror> result) {
    Types types = checker.getTypeUtils();
    // A local or anonymous class is enclosed by a method, constructor, or initializer, which is
    // in turn enclosed by a class.  A static declaration has no enclosing instance, so neither does
    // anything declared within it; see `TypesUtils.hasEnclosingInstanceOfType`.
    for (Element e = TypesUtils.getTypeElement(classType);
        e != null && !ElementUtils.isStatic(e); ) {
      Element enclosing = e.getEnclosingElement();
      if (enclosing == null || enclosing.getKind() == ElementKind.PACKAGE) {
        break;
      }
      if (enclosing instanceof TypeElement enclosingClass) {
        TypeMirror enclosingType = enclosingClass.asType();
        boolean present = false;
        for (TypeMirror t : result) {
          if (types.isSameType(types.erasure(t), types.erasure(enclosingType))) {
            present = true;
            break;
          }
        }
        if (!present) {
          result.add(enclosingType);
        }
      }
      e = enclosing;
    }
  }

  /**
   * Returns true if an object of the given class has an enclosing instance, either for the class
   * itself or for one of its superclasses.
   *
   * @param classType the type of a class or interface
   * @return true if an object of the given class has an enclosing instance
   */
  private boolean hasEnclosingInstance(TypeMirror classType) {
    List<TypeMirror> enclosingTypes = new ArrayList<>(1);
    for (TypeMirror t = classType;
        t instanceof DeclaredType declaredType;
        t = ((TypeElement) declaredType.asElement()).getSuperclass()) {
      addEnclosingInstanceTypes(t, enclosingTypes);
      if (!enclosingTypes.isEmpty()) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the receiver of the given method or constructor invocation, as {@link
   * #expressionFromTree} represents it, but with {@code super} replaced by {@code this}. For
   * example, the receiver of {@code super.m()} is {@code this}, and so is that of {@code
   * super(...)}. The receiver of {@code Outer.super.m()} is {@code Outer.this}. The receiver of
   * {@code Iface.super.m()}, where {@code Iface} is a superinterface of the current class, is
   * {@code this}, represented as a {@link ThisReference} of type {@code Iface}.
   *
   * @param node a method invocation, or a {@code this(...)} or {@code super(...)} call
   * @param invokedElem the invoked method or constructor
   * @param thisType the type of {@code this} in the code that contains {@code node}
   * @return the receiver of {@code node}
   */
  private static JavaExpression callSiteReceiver(
      MethodInvocationTree node, ExecutableElement invokedElem, TypeMirror thisType) {
    if (invokedElem.getKind() == ElementKind.CONSTRUCTOR) {
      return new ThisReference(thisType);
    }
    ExpressionTree receiverTree = TreeUtils.getReceiverTree(node);
    if (receiverTree != null && !ElementUtils.isStatic(invokedElem)) {
      ThisReference qualifiedSuper = qualifiedSuperAsThis(receiverTree);
      return qualifiedSuper != null ? qualifiedSuper : expressionFromTree(receiverTree, thisType);
    }
    if (receiverTree == null && !ElementUtils.isStatic(invokedElem)) {
      TypeMirror receiverType = LocalAssignmentScanner.implicitReceiverType(invokedElem, thisType);
      if (receiverType != null) {
        return new ThisReference(receiverType);
      }
    }
    return superToThisExceptCallReceivers(JavaExpression.getReceiver(node), thisType);
  }

  /**
   * Returns the tree at the given call site that the given expression denotes in its entirety: the
   * receiver if the expression is the callee's own {@code this}, or the corresponding argument if
   * the expression is a formal parameter. Returns null if the expression is neither, or if there is
   * no such tree.
   *
   * <p>A larger expression that merely <em>contains</em> {@code this} or a formal parameter, such
   * as {@code this.f}, has no such tree: {@code this.f} denotes a different object than {@code
   * this} does, and that object might have existed before the call.
   *
   * @param atDeclaration an expression written at the declaration of the invoked method
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}
   * @param invokedElem the invoked method or constructor
   * @param receiverTree the receiver at the call site, or null if there is none
   * @param argTrees the arguments at the call site
   * @return the tree that {@code atDeclaration} denotes at the call site, or null if there is none
   */
  protected static @Nullable ExpressionTree callSiteTree(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      ExecutableElement invokedElem,
      @Nullable ExpressionTree receiverTree,
      List<? extends ExpressionTree> argTrees) {
    if (atDeclaration instanceof ThisReference thisReference) {
      return isPossiblyEnclosingInstance(thisReference.getType(), calleeThisType)
          ? null
          : receiverTree;
    }
    if (atDeclaration instanceof FormalParameter formalParameter) {
      // `FormalParameter.getIndex` is 1-based.
      int index = formalParameter.getIndex();
      if (invokedElem.isVarArgs() && index == invokedElem.getParameters().size()) {
        // The last formal parameter of a varargs method may stand for an array that the call site
        // creates out of several arguments, rather than for a single argument expression.  That
        // array is freshly allocated, which `isFreshlyAllocated` recognizes after viewpoint
        // adaptation turns the formal parameter into an `ArrayCreation`.
        return null;
      }
      if (index <= argTrees.size()) {
        return argTrees.get(index - 1);
      }
    }
    return null;
  }

  /**
   * Returns true if the given tree is a {@code new} expression for an object, possibly within
   * parentheses and reference casts, so its value is an object that the code being checked just
   * created. Modifying such an object is not a side effect that is visible to the caller.
   *
   * <p>This test is made on the tree rather than on the {@link JavaExpression}, because {@link
   * JavaExpression#fromTree} maps such a tree to {@link
   * org.checkerframework.dataflow.expression.Unknown}, which does not record that the object is
   * freshly allocated. A {@code new} expression for an <em>array</em> needs no such treatment:
   * {@code fromTree} maps it to an {@link ArrayCreation}, which {@link #isFreshlyAllocated}
   * recognizes.
   *
   * @param tree an expression tree
   * @return true if the given tree is a {@code new} expression for an object
   */
  protected static boolean isNewObjectTree(ExpressionTree tree) {
    return TreeUtils.withoutParensOrReferenceCasts(tree) instanceof NewClassTree;
  }

  // An enhanced `for` loop and a try-with-resources statement contain calls that appear only after
  // the compiler desugars them.  `visitEnhancedForLoop` and `visitTry` check those calls.  The
  // methods they call are supposed to side effect at most the receiver, so these checks should
  // rarely report anything.
  //
  // One other desugaring introduces an implicit call: string concatenation calls `toString()` on a
  // reference operand.  That call is not checked, so an overriding `toString()` that modifies
  // arbitrary state goes unreported; for example, `String s = "" + f;` in a method annotated
  // `@SideEffectsOnly("this")` runs `f.toString()`.  This matches `PurityChecker`, which also does
  // not treat string concatenation as a call.

  @Override
  public Void visitEnhancedForLoop(EnhancedForLoopTree node, Void aVoid) {
    if (assumeSideEffectFree) {
      // The user asked that every callee be assumed to modify nothing.
      return super.visitEnhancedForLoop(node, aVoid);
    }
    ExpressionTree iterableExpr = node.getExpression();
    TypeMirror iterableType = TreeUtils.typeOf(iterableExpr);
    // A loop over an array calls no method.  A loop over an `Iterable` is compiled to
    //   `Iterator<T> i = expr.iterator(); while (i.hasNext()) { T x = i.next(); ... }`
    // so it calls `iterator()` on `expr`, then `hasNext()` and `next()` on the iterator.
    if (iterableType.getKind() != TypeKind.ARRAY) {
      ExecutableElement iteratorMethod =
          ElementUtils.resolveNoArgumentCall(
              iterableType, "iterator", checker.getProcessingEnvironment());
      if (iteratorMethod == null) {
        checker.reportErrorOnce(node, "purity.unknown.sideeffectsonly", "iterator");
        return super.visitEnhancedForLoop(node, aVoid);
      }
      // A `new` expression has no `JavaExpression` representation, but the object it creates is
      // one that no caller can refer to, which is what a null receiver denotes.  Its enclosing
      // instances, if any, are checked.
      if (TreeUtils.withoutParensOrReferenceCasts(iterableExpr)
          instanceof NewClassTree newIterable) {
        checkImplicitCall(node, iteratorMethod, null, newIterable, false);
      } else {
        checkImplicitCall(node, iteratorMethod, expressionFromTree(iterableExpr, thisType));
      }
      // The receiver of `hasNext()` and `next()` is the iterator.  Only the compiler-generated
      // variable `i` refers to the iterator, and `iterator()` is assumed to return a new object, so
      // no caller can observe a modification of the iterator itself, such as advancing it.  A null
      // receiver denotes such an object.  Anything else that `hasNext()` or `next()` modifies is
      // still checked.
      //
      // The iterator's `this` covers its enclosing instances, which existed before the call.  If
      // the declared return type of `iterator()` is a class that has an enclosing instance, as an
      // inner class `Itr` of the iterable does, then a callee that may modify the iterator may
      // modify that enclosing instance, which cannot be written here; that is reported as unknown.
      // Otherwise, as for the common return type `Iterator`, the class of the iterator is not
      // known, so neither are its enclosing instances.  They are not checked.  Reporting them as
      // unknown would reject nearly every loop, because `Iterator.next()` is annotated
      // `@SideEffectsOnly("this")`.
      TypeMirror iteratorType = iteratorMethod.getReturnType();
      boolean iteratorHasEnclosingInstance = hasEnclosingInstance(iteratorType);
      for (String iteratorMethodName : new String[] {"hasNext", "next"}) {
        ExecutableElement iteratorElem =
            ElementUtils.resolveNoArgumentCall(
                iteratorType, iteratorMethodName, checker.getProcessingEnvironment());
        if (iteratorElem == null) {
          checker.reportErrorOnce(node, "purity.unknown.sideeffectsonly", iteratorMethodName);
        } else {
          checkImplicitCall(node, iteratorElem, null, null, iteratorHasEnclosingInstance);
        }
      }
    }
    return super.visitEnhancedForLoop(node, aVoid);
  }

  @Override
  public Void visitTry(TryTree node, Void aVoid) {
    if (assumeSideEffectFree) {
      // The user asked that every callee be assumed to modify nothing.
      return super.visitTry(node, aVoid);
    }
    for (Tree resource : node.getResources()) {
      // Each resource's `close()` method is called when the block exits.
      JavaExpression resourceExpr;
      if (resource instanceof VariableTree variableTree) {
        resourceExpr = JavaExpression.fromVariableTree(variableTree);
      } else {
        resourceExpr = expressionFromTree((ExpressionTree) resource, thisType);
      }
      ExecutableElement closeMethod =
          ElementUtils.resolveNoArgumentCall(
              TreeUtils.typeOf(resource), "close", checker.getProcessingEnvironment());
      if (closeMethod == null) {
        checker.reportErrorOnce(resource, "purity.unknown.sideeffectsonly", "close");
      } else {
        checkImplicitCall(resource, closeMethod, resourceExpr);
      }
    }
    return super.visitTry(node, aVoid);
  }

  /**
   * Checks a call that the compiler introduces when it desugars the source code, and records any
   * side effect of it that is beyond what the {@link SideEffectsOnly} annotation of the method
   * being checked permits.
   *
   * @param node the tree to report an error at
   * @param invokedElem the implicitly invoked method or constructor, which takes no arguments
   * @param receiver the receiver of the call, or null if the receiver is an object that no caller
   *     can refer to: one that the desugaring created, or one that a {@code new} expression in the
   *     code being checked created
   */
  protected void checkImplicitCall(
      Tree node, ExecutableElement invokedElem, @Nullable JavaExpression receiver) {
    checkImplicitCall(node, invokedElem, receiver, null, false);
  }

  /**
   * Checks a call that the compiler introduces when it desugars the source code, and records any
   * side effect of it that is beyond what the {@link SideEffectsOnly} annotation of the method
   * being checked permits.
   *
   * @param node the tree to report an error at
   * @param invokedElem the implicitly invoked method or constructor, which takes no arguments
   * @param receiver the receiver of the call, or null if the receiver is an object that no caller
   *     can refer to: one that the desugaring created, or one that a {@code new} expression in the
   *     code being checked created
   * @param newReceiver the {@code new} expression whose value is the receiver, if {@code receiver}
   *     is null because of such an expression; otherwise null. The callee may modify the enclosing
   *     instances of the object that it creates.
   * @param receiverEnclosingInstancesUnknown true if {@code receiver} and {@code newReceiver} are
   *     null and the receiver might have an enclosing instance that cannot be written in the code
   *     being checked. A callee that may modify its receiver may then modify that enclosing
   *     instance, which might have existed before the call.
   */
  private void checkImplicitCall(
      Tree node,
      ExecutableElement invokedElem,
      @Nullable JavaExpression receiver,
      @Nullable NewClassTree newReceiver,
      boolean receiverEnclosingInstancesUnknown) {
    if (modifiesNothing(invokedElem)) {
      return;
    }
    JavaExpression unresolvedReceiver = receiver;
    if (receiver != null) {
      // As at an explicit call, as in `Inner alias = this; try (alias) {}` in a constructor.
      receiver = resolveObjectUnderConstruction(receiver);
    }
    AnnotatedTypeFactory atypeFactory = checker.getTypeFactory();
    // The callee might inherit its `@SideEffectsOnly` annotation rather than declare it, and
    // `@SideEffectsOnly` is not inherited as an annotation, so `getDeclAnnotation` would not find
    // it; see `AnnotatedTypeFactory.getSideEffectsOnlyExpressionMap`.
    Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
        atypeFactory.getSideEffectsOnlyExpressionMap(invokedElem);
    if (seOnlyExpressionStrings == null) {
      // The callee has no side-effect annotation, so it might modify arbitrary state.
      checker.reportErrorOnce(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return;
    }

    for (Map.Entry<ExecutableElement, List<String>> entry : seOnlyExpressionStrings.entrySet()) {
      // The method whose `@SideEffectsOnly` annotation contains the expressions.  It is the
      // invoked method, unless the invoked method inherits the annotation.
      ExecutableElement declaringMethod = entry.getKey();
      TypeMirror calleeThisType = declaringMethod.getEnclosingElement().asType();
      for (String exprString : entry.getValue()) {
        JavaExpression atDeclaration;
        try {
          // An expression is parsed in the scope of the method that declares it, which is not
          // necessarily the scope of `invokedElem`.
          atDeclaration = StringToJavaExpression.atMethodDecl(exprString, declaringMethod, checker);
        } catch (JavaExpressionParseException ex) {
          checker.reportErrorOnce(
              node,
              "purity.unparseable.sideeffectsonly",
              exprString,
              ElementUtils.getSimpleDescription(invokedElem));
          return;
        }
        atDeclaration =
            normalizeCalleeSideEffectsOnlyExpression(
                atDeclaration, calleeThisType, node, invokedElem);
        if (atDeclaration == null) {
          // The error has been reported.
          return;
        }
        JavaExpression atCallSite;
        if (receiver == null) {
          if (atDeclaration instanceof ThisReference thisReference
              && !isPossiblyEnclosingInstance(thisReference.getType(), calleeThisType)) {
            // The expression is the object that no caller can refer to, so modifying it is not a
            // side effect that is visible to the caller.  The callee may still modify the enclosing
            // instances of an object that a `new` expression created.
            if (receiverEnclosingInstancesUnknown) {
              checker.reportErrorOnce(
                  node,
                  "purity.unknown.sideeffectsonly",
                  ElementUtils.getSimpleDescription(invokedElem));
              return;
            }
            List<JavaExpression> enclosing =
                enclosingInstancesOfFreshValue(newReceiver, null, node, invokedElem);
            if (enclosing == null) {
              // The error has been reported.
              return;
            }
            for (JavaExpression enclosingInstance : enclosing) {
              if (isDisallowedSideEffectedExpression(enclosingInstance)) {
                disallowedSideEffects.add(IPair.of(node, enclosingInstance));
              }
            }
            continue;
          }
          if (newReceiver != null && mentionsEnclosingInstance(atDeclaration, calleeThisType)) {
            // As at an explicit call such as `new Inner().bumpOuter()`.
            List<JavaExpression> enclosing =
                atFreshReceiver(
                    atDeclaration,
                    calleeThisType,
                    Collections.singletonList(newReceiver),
                    false,
                    Collections.emptyList(),
                    node,
                    invokedElem);
            if (enclosing == null) {
              // The error has been reported.
              return;
            }
            for (JavaExpression enclosingInstance : enclosing) {
              if (isDisallowedSideEffectedExpression(enclosingInstance)) {
                disallowedSideEffects.add(IPair.of(node, enclosingInstance));
              }
            }
            continue;
          }
          if (atDeclaration.containedOfClass(ThisReference.class) != null) {
            // The expression is reached through the object that no caller can refer to.  That
            // object is not nameable here, so the expression cannot be viewpoint-adapted; and its
            // value may be an object that existed before the call, so it cannot be dismissed as
            // unobservable either.
            checker.reportErrorOnce(
                node,
                "purity.unknown.sideeffectsonly",
                ElementUtils.getSimpleDescription(invokedElem));
            return;
          }
          // The expression mentions no `this`, so viewpoint adaptation would not change it.
          atCallSite = atDeclaration;
        } else {
          List<NewClassTree> creations =
              mentionsEnclosingInstance(atDeclaration, calleeThisType)
                  ? freshReceiverCreations(null, receiver, node)
                  : null;
          if (creations != null) {
            // As at an explicit call on a local variable that holds a new object.
            List<JavaExpression> enclosing =
                atFreshReceiver(
                    atDeclaration,
                    calleeThisType,
                    creations,
                    true,
                    Collections.emptyList(),
                    node,
                    invokedElem);
            if (enclosing == null) {
              // The error has been reported.
              return;
            }
            for (JavaExpression enclosingInstance : enclosing) {
              if (isDisallowedSideEffectedExpression(enclosingInstance)) {
                disallowedSideEffects.add(IPair.of(node, enclosingInstance));
              }
            }
            continue;
          }
          assert unresolvedReceiver != null
              : "@AssumeAssertion(nullness): unresolvedReceiver is null only if receiver is";
          atCallSite =
              atCallSite(
                  atDeclaration,
                  calleeThisType,
                  receiverForEffect(atDeclaration, calleeThisType, unresolvedReceiver, receiver),
                  Collections.emptyList(),
                  node,
                  invokedElem);
          if (atCallSite == null) {
            // The error has been reported.
            return;
          }
          // As at an explicit call, such as `for (Object o : this)` in a constructor, or a loop
          // over a local variable that holds a new object.
          List<JavaExpression> enclosing =
              enclosingInstancesAtObjectUnderConstruction(
                  atDeclaration,
                  calleeThisType,
                  receiver,
                  Collections.emptyList(),
                  node,
                  invokedElem);
          if (enclosing == null) {
            // The error has been reported.
            return;
          }
          List<JavaExpression> freshEnclosing =
              enclosingInstancesOfFreshValue(null, atCallSite, node, invokedElem);
          if (freshEnclosing == null) {
            // The error has been reported.
            return;
          }
          for (List<JavaExpression> enclosingInstances : List.of(enclosing, freshEnclosing)) {
            for (JavaExpression enclosingInstance : enclosingInstances) {
              if (isDisallowedSideEffectedExpression(enclosingInstance)) {
                disallowedSideEffects.add(IPair.of(node, enclosingInstance));
              }
            }
          }
        }
        if (isDisallowedSideEffectedExpression(atCallSite)) {
          disallowedSideEffects.add(IPair.of(node, atCallSite));
        }
      }
    }
  }

  /**
   * Returns the given arguments of a method or constructor invocation, each converted by {@link
   * #expressionFromTree}. If the invocation passes several arguments to a varargs formal parameter,
   * they are combined into one {@link ArrayCreation}.
   *
   * @param invokedElem the invoked method or constructor
   * @param invocation the invocation
   * @param argTrees the arguments of {@code invocation}
   * @return the arguments, one per formal parameter of {@code invokedElem}
   */
  private List<JavaExpression> argumentsFromTrees(
      ExecutableElement invokedElem,
      ExpressionTree invocation,
      List<? extends ExpressionTree> argTrees) {
    return JavaExpression.argumentTreesToJavaExpressions(
        invokedElem, invocation, argTrees, arg -> expressionFromTree(arg, thisType));
  }

  /**
   * Returns {@code atDeclaration} viewpoint-adapted to a call: each formal parameter is replaced by
   * the corresponding argument, the callee's own {@code this} is replaced by the receiver, and each
   * enclosing instance, such as {@code Outer.this}, is replaced by the corresponding enclosing
   * instance of the receiver. Returns null, after reporting {@code purity.unknown.sideeffectsonly},
   * if no expression at the call site stands for an enclosing instance.
   *
   * <p>An enclosing instance of the receiver can be written at the call site only if the receiver
   * is {@code this} or an enclosing instance, and its class is the one that declares the callee.
   * Then the expression for the enclosing instance is the same at the declaration and at the call
   * site. (The receiver's class might instead inherit the callee from a superclass that is also an
   * inner class, as {@code Sub} does in {@code class Outer { class Super {} class Sub extends Super
   * {} }}. An object of class {@code Sub} has two enclosing instances of class {@code Outer}, which
   * can differ. If the receiver is {@code this} and the code being checked is not a constructor,
   * then the result distinguishes them as {@link #inheritedExpression} does, so that it is
   * comparable to an inherited annotation.) At a superclass constructor invocation, such as {@code
   * owner.super()} or {@code super()}, the enclosing instance of the superclass is determined by
   * {@link #enclosingInstanceAtSuperCall}.
   *
   * <p>For any other receiver, the result is an overapproximation: the receiver itself. An
   * enclosing instance is reached through the object that it encloses, as {@link
   * #containsAsReceiverSameInstances} explains, so an annotation that covers the receiver also
   * covers what the callee modifies. This does not hold if the receiver is an object that the code
   * being checked created, including {@code this} in a constructor: modifying such an object is
   * permitted, but its enclosing instance existed before the call.
   *
   * @param atDeclaration an expression written at the declaration of the callee, normalized by
   *     {@link #normalizeCalleeSideEffectsOnlyExpression}
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}
   * @param receiver the receiver of the call
   * @param arguments the arguments of the call
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @return the expression, written at the call site, or null if it cannot be
   */
  private @Nullable JavaExpression atCallSite(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      JavaExpression receiver,
      List<JavaExpression> arguments,
      Tree node,
      ExecutableElement invokedElem) {
    if (mentionsEnclosingInstance(atDeclaration, calleeThisType)
        && !(receiver instanceof ThisReference
            && isSameClass(receiver.getType(), calleeThisType))) {
      if (invokedElem.getKind() == ElementKind.CONSTRUCTOR) {
        // The call is a superclass constructor invocation: explicit, as in `super(...)` or
        // `owner.super(...)`, or inserted by the compiler, in which case `node` is the constructor
        // being checked.  (At a `this(...)` call, the callee's class is that of the receiver.)
        UnaryOperator<JavaExpression> enclosingInstance =
            enclosingInstanceAtSuperCall(
                atDeclaration,
                node instanceof MethodInvocationTree superCall ? superCall : null,
                calleeThisType);
        if (enclosingInstance != null) {
          return replaceThisAndParameters(
              atDeclaration, calleeThisType, receiver, enclosingInstance, arguments);
        }
      }
      TypeElement calleeClass = TypesUtils.getTypeElement(calleeThisType);
      TypeElement thisClass = TypesUtils.getTypeElement(thisType);
      // In a constructor, the enclosing instance of a superclass part is a pre-existing object that
      // `this` does not cover, so it is handled below.  The callee's class is not a superclass of
      // the class of `this` if the receiver is a cast, as in `((Sub) this).m()`.
      if (thisCoversEnclosingInstances
          && receiver instanceof ThisReference receiverThis
          && denotesThis(receiverThis, thisType)
          && calleeClass != null
          && thisClass != null
          && isSubclassOrSame(thisClass, calleeClass, new HashSet<>(4))) {
        return replaceThisAndParameters(
            atDeclaration,
            calleeThisType,
            receiver,
            enclosing ->
                superclassPartEnclosingInstance(
                    enclosing, calleeClass, thisClass, checker.getTypeFactory()),
            arguments);
      }
      boolean receiverIsNew =
          isFreshlyAllocated(receiver)
              || isReachedThroughUnknown(receiver)
              || (!thisCoversEnclosingInstances
                  && receiver instanceof ThisReference
                  && !isPossiblyEnclosingInstance(receiver.getType(), thisType));
      if (!receiverIsNew && isReachedThroughThis(atDeclaration)) {
        return receiver;
      }
      checker.reportErrorOnce(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return null;
    }
    return replaceThisAndParameters(
        atDeclaration, calleeThisType, receiver, UnaryOperator.identity(), arguments);
  }

  /**
   * Returns a function that maps each enclosing instance, such as {@code Outer.this}, in {@code
   * atDeclaration} to the expression for it at a superclass constructor invocation in the
   * constructor being checked. Returns null if no expression in the constructor being checked
   * stands for one of them; for example, if {@code atDeclaration} mentions an enclosing instance of
   * a member superclass other than its immediately enclosing instance, and the immediately
   * enclosing instance is given by a qualifier such as {@code owner} in {@code owner.super()}. If
   * instead the immediately enclosing instance is the lexically enclosing instance of its class,
   * such as {@code Outer.this}, then so is each farther enclosing instance, such as {@code
   * Grand.this}.
   *
   * <p>The immediately enclosing instance of the object under construction with respect to the
   * superclass is determined as follows (JLS 8.8.7.1):
   *
   * <ul>
   *   <li>At a qualified invocation, such as {@code owner.super(...)}, it is the qualifier. For
   *       example, if {@code Parent} is an inner member class of {@code Outer}, then in {@code
   *       owner.super()}, which invokes a constructor of {@code Parent}, the constructor's {@code
   *       Outer.this} is {@code owner}.
   *   <li>At an unqualified invocation of a constructor of an inner member class, whether written
   *       as {@code super(...)} or inserted by the compiler, it is {@code O.this}, where {@code O}
   *       is the innermost lexically enclosing class of the class being constructed of which the
   *       superclass is a member.
   *   <li>For a local superclass, it is the same object as the one that its enclosing instance
   *       denotes in the constructor being checked, which is within the scope of the local class.
   * </ul>
   *
   * The constructor's own {@code this} is still the object under construction.
   *
   * @param atDeclaration an expression written at the declaration of the invoked constructor
   * @param node the superclass constructor invocation, or null if the compiler inserts it
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}: the superclass
   * @return a function from enclosing instances to their expressions in the constructor being
   *     checked, or null
   */
  private @Nullable UnaryOperator<JavaExpression> enclosingInstanceAtSuperCall(
      JavaExpression atDeclaration,
      @Nullable MethodInvocationTree node,
      TypeMirror calleeThisType) {
    TypeElement superclass = TypesUtils.getTypeElement(calleeThisType);
    if (superclass == null || ElementUtils.isStatic(superclass)) {
      return null;
    }
    if (superclass.getNestingKind() == NestingKind.LOCAL) {
      return UnaryOperator.identity();
    }
    if (superclass.getNestingKind() != NestingKind.MEMBER
        || !(superclass.getEnclosingElement() instanceof TypeElement immediatelyEnclosingClass)) {
      return null;
    }
    JavaExpression immediatelyEnclosingInstance;
    if (node != null && node.getMethodSelect() instanceof MemberSelectTree methodSelect) {
      immediatelyEnclosingInstance = expressionFromTree(methodSelect.getExpression(), thisType);
    } else {
      TypeElement thisClass = TypesUtils.getTypeElement(thisType);
      TypeElement memberOf =
          thisClass == null ? null : unqualifiedSuperEnclosingClass(superclass, thisClass);
      if (memberOf == null) {
        return null;
      }
      immediatelyEnclosingInstance = new ThisReference(memberOf.asType());
    }
    TypeMirror immediatelyEnclosingType = immediatelyEnclosingClass.asType();
    if (immediatelyEnclosingInstance instanceof ThisReference
        && isSameClass(immediatelyEnclosingInstance.getType(), immediatelyEnclosingType)) {
      // The immediately enclosing instance is the lexically enclosing instance of the superclass's
      // immediately enclosing class, so each farther enclosing instance, such as `Grand.this`, is
      // also the lexically enclosing instance of its class.
      return UnaryOperator.identity();
    }
    for (ThisReference thisReference : thisReferences(atDeclaration)) {
      if (isPossiblyEnclosingInstance(thisReference.getType(), calleeThisType)
          && !isSameClass(thisReference.getType(), immediatelyEnclosingType)) {
        return null;
      }
    }
    return enclosing -> immediatelyEnclosingInstance;
  }

  /**
   * Returns {@code expr} with the callee's {@code this}, its enclosing instances, and its formal
   * parameters replaced. If the call site creates an array for a formal parameter, as when it
   * passes several arguments to a varargs formal parameter, then an access to a known element of
   * that array, such as {@code #1[0]}, is replaced by the element. So is such an array access
   * within a replacement, such as the argument {@code (new Object[] {x, y})[0]}. See {@link
   * ArrayAccess#resolveInitializers}.
   *
   * @param expr an expression written at the declaration of a method or constructor
   * @param calleeThisType the type of {@code this} in {@code expr}
   * @param ownThis the replacement for the callee's own {@code this}
   * @param enclosingInstance maps an enclosing instance, such as {@code Outer.this}, to its
   *     replacement
   * @param arguments the replacements for the formal parameters
   * @return the expression, with {@code this}, enclosing instances, and formal parameters replaced
   */
  public static JavaExpression replaceThisAndParameters(
      JavaExpression expr,
      TypeMirror calleeThisType,
      JavaExpression ownThis,
      UnaryOperator<JavaExpression> enclosingInstance,
      List<JavaExpression> arguments) {
    // Do this after the replacement, to also resolve array accesses within the replacements.
    return ArrayAccess.resolveInitializers(
        replaceThisAndParametersUnresolved(
            expr, calleeThisType, ownThis, enclosingInstance, arguments));
  }

  /**
   * Returns {@code expr} with the callee's {@code this}, its enclosing instances, and its formal
   * parameters replaced. Unlike {@link #replaceThisAndParameters}, this method does not replace an
   * access to an element of an array that the call site creates by the element.
   *
   * @param expr an expression written at the declaration of a method or constructor
   * @param calleeThisType the type of {@code this} in {@code expr}
   * @param ownThis the replacement for the callee's own {@code this}
   * @param enclosingInstance maps an enclosing instance, such as {@code Outer.this}, to its
   *     replacement
   * @param arguments the replacements for the formal parameters
   * @return the expression, with {@code this}, enclosing instances, and formal parameters replaced
   */
  public static JavaExpression replaceThisAndParametersUnresolved(
      JavaExpression expr,
      TypeMirror calleeThisType,
      JavaExpression ownThis,
      UnaryOperator<JavaExpression> enclosingInstance,
      List<JavaExpression> arguments) {
    return new JavaExpressionConverter() {
      @Override
      protected JavaExpression visitThisReference(ThisReference thisExpr, Void unused) {
        return isPossiblyEnclosingInstance(thisExpr.getType(), calleeThisType)
            ? enclosingInstance.apply(thisExpr)
            : ownThis;
      }

      @Override
      protected JavaExpression visitFormalParameter(FormalParameter parameterExpr, Void unused) {
        // `FormalParameter.getIndex` is 1-based.
        int index = parameterExpr.getIndex() - 1;
        return index < arguments.size() ? arguments.get(index) : parameterExpr;
      }
    }.convert(expr);
  }

  /**
   * Returns true if the given expression contains a reference to an enclosing instance, such as
   * {@code Outer.this}.
   *
   * @param expr an expression
   * @param exprThisType the type of {@code this} in {@code expr}
   * @return true if {@code expr} contains a reference to an enclosing instance
   */
  public static boolean mentionsEnclosingInstance(JavaExpression expr, TypeMirror exprThisType) {
    for (ThisReference thisReference : thisReferences(expr)) {
      if (isPossiblyEnclosingInstance(thisReference.getType(), exprThisType)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given expression, which is written at the declaration of a method, mentions
   * an enclosing instance, such as {@code Outer.this}, that is not known to be {@code this} or an
   * enclosing instance at a call whose receiver is {@code receiver}.
   *
   * <p>For example, at the call {@code inner.m()}, no expression is known to denote the {@code
   * Outer.this} of {@code m}. At the call {@code this.m()}, it is {@code Outer.this}, unless {@code
   * m} is inherited from a superclass whose part of {@code this} might have a different enclosing
   * instance.
   *
   * @param atDeclaration an expression written at the declaration of a method or constructor
   * @param declaringThisType the type of {@code this} in {@code atDeclaration}
   * @param receiver the receiver of a call to the method or constructor
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return true if {@code atDeclaration} mentions an enclosing instance that is not known to be
   *     {@code this} or an enclosing instance at the call
   */
  public static boolean mentionsUnknownEnclosingInstance(
      JavaExpression atDeclaration,
      TypeMirror declaringThisType,
      JavaExpression receiver,
      AnnotatedTypeFactory atypeFactory) {
    if (!mentionsEnclosingInstance(atDeclaration, declaringThisType)) {
      return false;
    }
    // The type of a `super` receiver is the superclass, so it does not indicate whether the
    // superclass's part of `this` has the same enclosing instances as `this`.
    if (!(receiver instanceof ThisReference)) {
      return true;
    }
    TypeElement declaringClass = TypesUtils.getTypeElement(declaringThisType);
    TypeElement receiverClass = TypesUtils.getTypeElement(receiver.getType());
    return declaringClass == null
        || receiverClass == null
        || !isSubclassOrSame(receiverClass, declaringClass, new HashSet<>(4))
        || !mostDerivedClassWithSameEnclosingInstances(declaringClass, receiverClass, atypeFactory)
            .equals(receiverClass);
  }

  /**
   * Returns true if a callee that may modify the given expression may also modify an enclosing
   * instance that no expression at the call site is known to denote.
   *
   * <p>A method whose {@link SideEffectsOnly} annotation lists an expression that denotes an
   * object, such as {@code this}, {@code #1}, {@code #1[0]}, or {@code #1.f}, may modify the
   * enclosing instances of that object, which are reached through it; see {@link
   * #containsAsReceiverSameInstances}. For example, if {@code Inner.clear()} is annotated
   * {@code @SideEffectsOnly("this")}, then the call {@code inner.clear()} may modify the {@code
   * Outer} that encloses {@code inner}. If instead the object is {@code this} at the call site,
   * then the enclosing instance is {@code Outer.this}, so the result is false; see {@link
   * #enclosingInstances}.
   *
   * <p>This method examines only the declared type of the object. If that type {@linkplain
   * #typeHasEnclosingInstance has no enclosing instance}, as is the case for {@code Iterator}, then
   * the result is false, even though the object's run-time class might be an inner class.
   *
   * @param atDeclaration an expression from a {@link SideEffectsOnly} annotation, written at the
   *     declaration of a method
   * @param declaringThisType the type of {@code this} in {@code atDeclaration}
   * @param method the invoked method, which might inherit the annotation
   * @param atCallSite {@code atDeclaration}, viewpoint-adapted to the call site
   * @return true if a method that may modify {@code atDeclaration} may also modify an enclosing
   *     instance that no expression at the call site is known to denote
   */
  public static boolean coversUnknownEnclosingInstance(
      JavaExpression atDeclaration,
      TypeMirror declaringThisType,
      ExecutableElement method,
      JavaExpression atCallSite) {
    if (atCallSite instanceof ThisReference || atCallSite instanceof SuperReference) {
      return false;
    }
    if (atDeclaration instanceof ThisReference thisReference) {
      return !isPossiblyEnclosingInstance(thisReference.getType(), declaringThisType)
          && typeHasEnclosingInstance(method.getEnclosingElement().asType());
    }
    return (atDeclaration instanceof FormalParameter
            || atDeclaration instanceof ArrayAccess
            || atDeclaration instanceof FieldAccess
            || atDeclaration instanceof MethodCall)
        && typeHasEnclosingInstance(atDeclaration.getType());
  }

  /**
   * Returns an expression, such as {@code Outer.this}, for each enclosing instance that is reached
   * through the given {@code this} or enclosing instance: those of its class and of its
   * superclasses, and their enclosing instances in turn. A callee that may modify {@code
   * thisReference} may also modify them.
   *
   * <p>An enclosing instance of a superclass might be an object that no expression denotes. The
   * result represents it by a {@link ThisReference} of its type, which is adequate for determining
   * what it might alias, but not for determining which object it is.
   *
   * @param thisReference {@code this} or an enclosing instance
   * @return an expression for each enclosing instance that is reached through {@code thisReference}
   */
  public static List<JavaExpression> enclosingInstances(ThisReference thisReference) {
    Set<TypeElement> enclosingClasses = new LinkedHashSet<>(2);
    addEnclosingInstanceClasses(
        TypesUtils.getTypeElement(thisReference.getType()), enclosingClasses);
    List<JavaExpression> result = new ArrayList<>(enclosingClasses.size());
    for (TypeElement enclosingClass : enclosingClasses) {
      result.add(new ThisReference(enclosingClass.asType()));
    }
    return result;
  }

  /**
   * Adds to {@code result} the class of each enclosing instance that is reached through an object
   * of the given class; see {@link #enclosingInstances}.
   *
   * @param classElt a class, or null to add nothing
   * @param result the set to add to
   */
  private static void addEnclosingInstanceClasses(
      @Nullable TypeElement classElt, Set<TypeElement> result) {
    for (TypeElement c = classElt; c != null; c = ElementUtils.getSuperClass(c)) {
      TypeElement enclosingClass = LocalAssignmentScanner.immediatelyEnclosingInstanceClass(c);
      if (enclosingClass != null && result.add(enclosingClass)) {
        addEnclosingInstanceClasses(enclosingClass, result);
      }
    }
  }

  /**
   * Returns true if a value of the given type is known to have an enclosing instance, or is an
   * array whose elements (or nested elements) are known to have one. A callee that may modify an
   * array may also modify the objects in it.
   *
   * <p>A class has an enclosing instance if the class itself or one of its superclasses is an inner
   * class. A type variable has one if its upper bound does, a wildcard has one if its extends bound
   * or the type parameter that it is a type argument for does, and an intersection type has one if
   * any of its bounds does.
   *
   * @param valueType a type
   * @return true if a value of type {@code valueType} is known to have an enclosing instance, or is
   *     an array whose elements are known to have one
   */
  private static boolean typeHasEnclosingInstance(TypeMirror valueType) {
    if (valueType instanceof ArrayType arrayType) {
      return typeHasEnclosingInstance(arrayType.getComponentType());
    }
    if (valueType instanceof TypeVariable typeVariable) {
      return typeHasEnclosingInstance(typeVariable.getUpperBound());
    }
    // An expression in an annotation can have a wildcard type, because its type is not captured.
    // For example, if `#1` has type `Box<? extends Inner>`, then `#1.get()` has type `? extends
    // Inner`.
    if (valueType instanceof WildcardType wildcardType) {
      TypeMirror extendsBound = wildcardType.getExtendsBound();
      if (extendsBound != null && typeHasEnclosingInstance(extendsBound)) {
        return true;
      }
      TypeParameterElement typeParameter = TypesUtils.wildcardToTypeParam(wildcardType);
      return typeParameter != null && typeHasEnclosingInstance(typeParameter.asType());
    }
    // In javac, an intersection type is also a `DeclaredType`, so test for it first.
    if (valueType instanceof IntersectionType intersectionType) {
      for (TypeMirror bound : intersectionType.getBounds()) {
        if (typeHasEnclosingInstance(bound)) {
          return true;
        }
      }
      return false;
    }
    TypeMirror type = valueType;
    while (type instanceof DeclaredType declaredType
        && declaredType.asElement() instanceof TypeElement c) {
      if (LocalAssignmentScanner.immediatelyEnclosingInstanceClass(c) != null) {
        return true;
      }
      type = c.getSuperclass();
    }
    return false;
  }

  /**
   * Returns true if the given expression is {@code this} or an enclosing instance, or is reached
   * through one of them by field accesses, array accesses, and method calls.
   *
   * @param expr an expression
   * @return true if {@code expr} is reached through {@code this} or an enclosing instance
   */
  private static boolean isReachedThroughThis(JavaExpression expr) {
    JavaExpression e = expr;
    while (true) {
      if (e instanceof FieldAccess fieldAccess) {
        e = fieldAccess.getReceiver();
      } else if (e instanceof ArrayAccess arrayAccess) {
        e = arrayAccess.getArray();
      } else if (e instanceof MethodCall methodCall) {
        e = methodCall.getReceiver();
      } else {
        return e instanceof ThisReference;
      }
    }
  }

  /**
   * Returns true if the given expression is unknown, or is reached through an unknown expression by
   * field accesses, array accesses, and method calls. Such an expression might denote an object
   * that the code being checked created, as {@code new Inner()} or {@code new Inner().next} might.
   *
   * <p>An unknown expression elsewhere, such as in the index of {@code a[(int) l]} or in an
   * argument of {@code a.get((int) l)}, does not make the result true: the value is still reached
   * through {@code a}.
   *
   * @param expr an expression
   * @return true if {@code expr} is reached through an unknown expression
   */
  private static boolean isReachedThroughUnknown(JavaExpression expr) {
    JavaExpression e = expr;
    while (true) {
      if (e instanceof FieldAccess fieldAccess) {
        e = fieldAccess.getReceiver();
      } else if (e instanceof ArrayAccess arrayAccess) {
        e = arrayAccess.getArray();
      } else if (e instanceof MethodCall methodCall) {
        e = methodCall.getReceiver();
      } else {
        return e.containsUnknown();
      }
    }
  }

  /**
   * Returns true if the given types are declared types of the same class or interface.
   *
   * @param type1 a type
   * @param type2 a type
   * @return true if {@code type1} and {@code type2} are types of the same class or interface
   */
  private static boolean isSameClass(TypeMirror type1, TypeMirror type2) {
    TypeElement class1 = TypesUtils.getTypeElement(type1);
    TypeElement class2 = TypesUtils.getTypeElement(type2);
    return class1 != null && class2 != null && class1.equals(class2);
  }

  /**
   * Returns the given expression, from a {@link SideEffectsOnly} annotation that a method inherits,
   * with the {@code this} of the method that declares the annotation replaced by the {@code this}
   * of the inheriting method.
   *
   * <p>The expression is parsed in the scope of the declaring method, so its {@code this} has the
   * type of the declaring class. In the inheriting method, the annotation applies to that method's
   * own receiver, whose type is the inheriting class. Without the replacement, if the inheriting
   * class is nested in the declaring class, as {@code Inner} is in {@code class Outer { void edit()
   * {} class Inner extends Outer { void edit() {} } }}, then the declaring method's {@code this}
   * would be mistaken for the enclosing instance {@code Outer.this}. A {@code this} of any other
   * type, such as an enclosing instance of the declaring class, is not replaced by the inheriting
   * method's {@code this}.
   *
   * <p>An enclosing instance of the declaring class is not necessarily the same object as the
   * enclosing instance of the same class in the inheriting class. If inner classes {@code Child}
   * and {@code Parent} of {@code Outer} satisfy {@code Child extends Parent}, then a constructor of
   * {@code Child} that calls {@code owner.super()} gives the {@code Parent} part of the object a
   * different {@code Outer.this} than {@code Child}'s own. Unless every constructor between the two
   * classes is known to pass on the same enclosing instance, the result contains a {@link
   * SuperclassPartEnclosingInstance}, which does not denote the same object as {@code Outer.this}
   * in the inheriting class.
   *
   * @param expr an expression, parsed in the scope of the declaring method
   * @param declaringThisType the type of {@code this} in the declaring method
   * @param inheritingThisType the type of {@code this} in the inheriting method
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return the expression, written in terms of the inheriting method's {@code this}
   */
  static JavaExpression inheritedExpression(
      JavaExpression expr,
      TypeMirror declaringThisType,
      TypeMirror inheritingThisType,
      AnnotatedTypeFactory atypeFactory) {
    TypeElement declaringClass = TypesUtils.getTypeElement(declaringThisType);
    TypeElement inheritingClass = TypesUtils.getTypeElement(inheritingThisType);
    if (declaringClass == null
        || inheritingClass == null
        || declaringClass.equals(inheritingClass)) {
      return expr;
    }
    return new JavaExpressionConverter() {
      @Override
      protected JavaExpression visitThisReference(ThisReference thisExpr, Void unused) {
        if (isSameClass(thisExpr.getType(), declaringThisType)) {
          return new ThisReference(inheritingThisType);
        }
        if (!isPossiblyEnclosingInstance(thisExpr.getType(), declaringThisType)) {
          return thisExpr;
        }
        return superclassPartEnclosingInstance(
            thisExpr, declaringClass, inheritingClass, atypeFactory);
      }
    }.convert(expr);
  }

  /**
   * Returns the given enclosing instance of the {@code superclass} part of {@code this}, written in
   * the code of {@code subclass}. The result is {@code enclosing} itself if the two classes are
   * known to have the same enclosing instances.
   *
   * <p>Otherwise, the immediately enclosing instance of the {@code superclass} part might be that
   * of {@code this}, but under a different name. In {@code class Owner { class Parent {} }} and
   * {@code class Derived extends Owner { class Child extends Parent {} }}, the code of {@code
   * Child} calls {@code Derived.this} what the code of {@code Parent} calls {@code Owner.this}.
   * Then the result is {@code Derived.this}.
   *
   * <p>In all other cases, the result is a {@link SuperclassPartEnclosingInstance}.
   *
   * @param enclosing an enclosing instance, such as {@code Outer.this}, written in the code of
   *     {@code superclass}
   * @param superclass a superclass of {@code subclass}
   * @param subclass the class of {@code this}
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return the enclosing instance, written in the code of {@code subclass}
   */
  private static JavaExpression superclassPartEnclosingInstance(
      JavaExpression enclosing,
      TypeElement superclass,
      TypeElement subclass,
      AnnotatedTypeFactory atypeFactory) {
    TypeElement partClass =
        mostDerivedClassWithSameEnclosingInstances(superclass, subclass, atypeFactory);
    if (partClass.equals(subclass)) {
      return enclosing;
    }
    TypeElement subclassEnclosingClass =
        LocalAssignmentScanner.immediatelyEnclosingInstanceClass(subclass);
    if (subclassEnclosingClass != null
        && superclass.getEnclosingElement() instanceof TypeElement superclassEnclosingClass
        && isSameClass(enclosing.getType(), superclassEnclosingClass.asType())
        && partHasSameImmediatelyEnclosingInstance(subclass, superclass, atypeFactory)) {
      return new ThisReference(subclassEnclosingClass.asType());
    }
    return new SuperclassPartEnclosingInstance(enclosing.getType(), partClass);
  }

  /**
   * An enclosing instance of the superclass part of {@code this}, where that enclosing instance is
   * not known to be the same object as the enclosing instance of {@code this} itself. For example,
   * if {@code Child} and {@code Parent} are inner classes of {@code Outer}, and a constructor of
   * {@code Child} calls {@code owner.super()}, then {@code Outer.this} in code of {@code Parent}
   * denotes {@code owner}. No expression in the code of {@code Child} denotes it.
   *
   * <p>It is syntactically equal to every {@link ThisReference}, as every {@link ThisReference} is.
   * Use {@link #sameInstance} to determine whether two of them denote the same object.
   */
  private static final class SuperclassPartEnclosingInstance extends ThisReference {

    /**
     * The most derived class for which the enclosing instance is known to be this one. Two such
     * references with the same type and the same {@code partClass} denote the same object.
     */
    final TypeElement partClass;

    /**
     * Creates a SuperclassPartEnclosingInstance.
     *
     * @param type the type of the enclosing instance
     * @param partClass the most derived class for which the enclosing instance is known to be this
     *     one
     */
    SuperclassPartEnclosingInstance(TypeMirror type, TypeElement partClass) {
      super(type);
      this.partClass = partClass;
    }
  }

  /**
   * Returns the most derived class, among {@code superclass}, {@code subclass}, and the classes
   * between them, whose enclosing instances are known to be those of {@code superclass}, within one
   * object of class {@code subclass}.
   *
   * @param superclass a class
   * @param subclass a class; if it is not a subclass of {@code superclass}, then it is returned
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return the most derived class whose enclosing instances are known to be those of {@code
   *     superclass}
   */
  private static TypeElement mostDerivedClassWithSameEnclosingInstances(
      TypeElement superclass, TypeElement subclass, AnnotatedTypeFactory atypeFactory) {
    // The classes from `subclass` up to but not including `superclass`.
    List<TypeElement> subclasses = new ArrayList<>(1);
    for (TypeElement c = subclass; !c.equals(superclass); ) {
      subclasses.add(c);
      if (!(c.getSuperclass() instanceof DeclaredType declaredSuperclass)) {
        // `superclass` is an interface, which is static and so has no enclosing instance.
        return subclass;
      }
      c = (TypeElement) declaredSuperclass.asElement();
    }
    TypeElement result = superclass;
    for (int i = subclasses.size() - 1; i >= 0; i--) {
      TypeElement c = subclasses.get(i);
      if (!passesOwnEnclosingInstance(c, result, atypeFactory)) {
        break;
      }
      result = c;
    }
    return result;
  }

  /**
   * Returns true if every constructor of the given class is known to give the superclass part of
   * the new object the same enclosing instances that the new object itself has. This is false if a
   * constructor contains a call such as {@code owner.super()}, or if the source code of the class
   * is not available.
   *
   * @param c a class
   * @param superclass the direct superclass of {@code c}
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return true if {@code superclass}'s part of an object of class {@code c} is known to have the
   *     same enclosing instances as the object itself
   */
  private static boolean passesOwnEnclosingInstance(
      TypeElement c, TypeElement superclass, AnnotatedTypeFactory atypeFactory) {
    if (superclass.getNestingKind() == NestingKind.LOCAL) {
      // `c` is within the scope of the local class, so both have the same enclosing instances.
      return true;
    }
    if (superclass.getNestingKind() != NestingKind.MEMBER
        || ElementUtils.isStatic(superclass)
        || !(superclass.getEnclosingElement() instanceof TypeElement immediatelyEnclosingClass)
        || !(atypeFactory.declarationFromElement(c) instanceof ClassTree classTree)) {
      return false;
    }
    return everyConstructorPasses(classTree, c, superclass, immediatelyEnclosingClass);
  }

  /**
   * Returns true if every constructor of the given class is known to pass {@code O.this}, where
   * {@code O} is the given enclosing class, as the immediately enclosing instance of the superclass
   * part of the new object.
   *
   * @param classTree the declaration of {@code c}
   * @param c a class
   * @param superclass the direct superclass of {@code c}, which is an inner member class
   * @param enclosingClass a class that lexically encloses {@code c}
   * @return true if every constructor of {@code c} is known to pass {@code enclosingClass}'s {@code
   *     this} as the immediately enclosing instance of the {@code superclass} part
   */
  private static boolean everyConstructorPasses(
      ClassTree classTree, TypeElement c, TypeElement superclass, TypeElement enclosingClass) {
    // True if an unqualified superclass constructor invocation passes `enclosingClass`'s `this`.
    boolean unqualifiedPasses =
        enclosingClass.equals(unqualifiedSuperEnclosingClass(superclass, c));
    boolean hasConstructor = false;
    for (Tree member : classTree.getMembers()) {
      if (!(member instanceof MethodTree constructor) || !TreeUtils.isConstructor(constructor)) {
        continue;
      }
      hasConstructor = true;
      MethodInvocationTree call = TreeUtils.getExplicitConstructorCall(constructor);
      if (call != null && TreeUtils.isThisConstructorCall(call)) {
        // The constructor to which this one delegates is examined too.
        continue;
      }
      if (call != null && call.getMethodSelect() instanceof MemberSelectTree methodSelect) {
        // The qualifier must be `Outer.this`, where `Outer` is `enclosingClass`.  A cast in the
        // qualifier is a reference cast, which preserves the object's identity.  Do not call
        // `withoutParensOrReferenceCasts`, because class `c` might not have been attributed.
        if (!(TreeUtils.withoutParensOrCasts(methodSelect.getExpression())
                instanceof MemberSelectTree qualifier)
            || !qualifier.getIdentifier().contentEquals("this")) {
          return false;
        }
        // The type is null if the compiler has not yet attributed class `c`.
        TypeMirror qualifierType = TreeUtils.typeOf(qualifier);
        if (qualifierType == null || !isSameClass(qualifierType, enclosingClass.asType())) {
          return false;
        }
      } else if (!unqualifiedPasses) {
        return false;
      }
    }
    // If no constructor is written, the default constructor calls `super()`.
    return hasConstructor || unqualifiedPasses;
  }

  /**
   * Returns the class {@code O} such that an unqualified superclass constructor invocation in the
   * given class passes {@code O.this} as the immediately enclosing instance of the superclass part:
   * the innermost lexically enclosing class of which the superclass is a member (JLS 8.8.7.1).
   *
   * @param superclass an inner member class
   * @param c the class that contains the superclass constructor invocation
   * @return the class of the immediately enclosing instance that an unqualified superclass
   *     constructor invocation passes, or null if there is none
   */
  private static @Nullable TypeElement unqualifiedSuperEnclosingClass(
      TypeElement superclass, TypeElement c) {
    for (TypeElement enclosing = LocalAssignmentScanner.immediatelyEnclosingInstanceClass(c);
        enclosing != null;
        enclosing = LocalAssignmentScanner.immediatelyEnclosingInstanceClass(enclosing)) {
      if (isMemberOf(superclass, enclosing)) {
        return enclosing;
      }
    }
    return null;
  }

  /**
   * Returns the no-argument method with the given name that a call on an expression of the given
   * type invokes, or null if there is no such method.
   *
   * @param receiverType the type of the receiver of the call
   * @param methodName the name of the method
   * @return the invoked method, or null if the type has no such method
   * @deprecated use {@link ElementUtils#resolveNoArgumentCall}
   */
  @Deprecated // 2026-10-27
  protected @Nullable ExecutableElement noArgumentMethod(
      TypeMirror receiverType, String methodName) {
    return ElementUtils.resolveNoArgumentCall(
        receiverType, methodName, checker.getProcessingEnvironment());
  }

  @Override
  public Void visitNewClass(NewClassTree node, Void aVoid) {
    ExecutableElement constructorElt = TreeUtils.elementFromUse(node);
    if (constructorElt == null) {
      return super.visitNewClass(node, aVoid);
    }
    if (modifiesNothing(constructorElt)) {
      return super.visitNewClass(node, aVoid);
    }
    AnnotatedTypeFactory atypeFactory = checker.getTypeFactory();
    // A constructor overrides nothing, so it cannot inherit a `@SideEffectsOnly` annotation, and
    // `getDeclAnnotation` finds every annotation that applies to it.
    AnnotationMirror seOnlyAnnotation =
        atypeFactory.getDeclAnnotation(constructorElt, SideEffectsOnly.class);
    if (seOnlyAnnotation == null) {
      // The constructor has no side-effect annotation, so it might modify arbitrary state.
      checker.reportErrorOnce(
          node,
          "purity.unknown.sideeffectsonly",
          ElementUtils.getSimpleDescription(constructorElt));
      return super.visitNewClass(node, aVoid);
    }

    // The constructor modifies at most the expressions listed in its own `@SideEffectsOnly`
    // annotation.
    for (JavaExpression expr :
        constructorSideEffectedExpressions(node, constructorElt, seOnlyAnnotation)) {
      if (isDisallowedSideEffectedExpression(expr)) {
        disallowedSideEffects.add(IPair.of(node, expr));
      }
    }
    return super.visitNewClass(node, aVoid);
  }

  /**
   * Returns the expressions that the invoked constructor side-effects: the arguments/elements of
   * its {@link SideEffectsOnly} annotation, viewpoint-adapted to the given call site.
   *
   * <p>The expression {@code this} is omitted from the result. In a constructor's annotation,
   * {@code this} is the object being constructed, which did not exist before the call, so modifying
   * it is not a side effect that is visible to the caller. A larger expression that merely
   * <em>contains</em> {@code this}, such as {@code this.f}, gets no such exemption: its value might
   * be an object that existed before the call, as it does for a constructor whose body contains
   * {@code this.f = p;} where {@code p} is a formal parameter.
   *
   * <p>An expression that denotes an object that {@linkplain #isNewObjectTree the call site
   * allocates} is also omitted, but the enclosing instances of such an object, or of an object that
   * a local variable in {@link #freshLocals} holds, are included; see {@link
   * #enclosingInstancesOfFreshValue}. The immediately enclosing instance of the object under
   * construction is omitted too, if the call site {@linkplain #isEnclosingInstanceCreatedAt creates
   * it}, but its own enclosing instances are included.
   *
   * <p>If an expression cannot be parsed, this reports {@code purity.unparseable.sideeffectsonly}
   * and returns an empty list, just as {@link #calleeSideEffectedExpressions} does.
   *
   * @param node a call to a constructor that is annotated with {@link SideEffectsOnly}
   * @param constructorElt the invoked constructor
   * @param seOnlyAnnotation the invoked constructor's {@link SideEffectsOnly} annotation
   * @return the expressions that the invoked constructor side-effects, viewpoint-adapted to {@code
   *     node}
   */
  protected List<JavaExpression> constructorSideEffectedExpressions(
      NewClassTree node, ExecutableElement constructorElt, AnnotationMirror seOnlyAnnotation) {
    List<String> exprStrings =
        checker.getTypeFactory().getSideEffectsOnlyExpressions(seOnlyAnnotation);
    List<JavaExpression> result = new ArrayList<>(exprStrings.size());
    TypeMirror calleeThisType = constructorElt.getEnclosingElement().asType();
    for (String exprString : exprStrings) {
      JavaExpression atDeclaration;
      try {
        atDeclaration = StringToJavaExpression.atMethodDecl(exprString, constructorElt, checker);
      } catch (JavaExpressionParseException ex) {
        checker.reportErrorOnce(
            node,
            "purity.unparseable.sideeffectsonly",
            exprString,
            ElementUtils.getSimpleDescription(constructorElt));
        return Collections.emptyList();
      }
      atDeclaration =
          normalizeCalleeSideEffectsOnlyExpression(
              atDeclaration, calleeThisType, node, constructorElt);
      if (atDeclaration == null) {
        // The error has been reported.
        return Collections.emptyList();
      }
      if (atDeclaration instanceof ThisReference thisReference
          && !isPossiblyEnclosingInstance(thisReference.getType(), calleeThisType)) {
        // The expression is the object under construction, which no caller can refer to, so
        // modifying it is not a side effect that is visible to the caller.
        continue;
      }
      if (atDeclaration instanceof ThisReference thisReference
          && isEnclosingInstanceCreatedAt(thisReference, node, calleeThisType)) {
        // The expression is the enclosing instance, which a `new` expression at the call site
        // creates, as in `(new Outer()).new Inner()`.  No caller can observe a modification of it.
        // An expression that is reached through it, such as `Outer.this.f`, gets no such
        // exemption: a field of the new object might be an object that existed before the call.
        // Nor do the enclosing instances of the new object.
        List<JavaExpression> farther =
            enclosingInstancesOfNewEnclosingInstance(node, false, node, constructorElt);
        if (farther == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        result.addAll(farther);
        continue;
      }
      UnaryOperator<JavaExpression> enclosingInstance =
          enclosingInstanceAtCreation(atDeclaration, node, calleeThisType);
      if (enclosingInstance == null) {
        // The expression is reached through the object under construction, or through an enclosing
        // instance of it that is not nameable at the call site.  The object under construction is
        // not nameable either, so the expression cannot be viewpoint-adapted; and its value may be
        // an object that existed before the call, so it cannot be dismissed as unobservable.
        checker.reportErrorOnce(
            node,
            "purity.unknown.sideeffectsonly",
            ElementUtils.getSimpleDescription(constructorElt));
        return Collections.emptyList();
      }
      // The receiver is null because the code above has already handled every expression that
      // mentions the constructor's `this`.
      ExpressionTree denotedTree =
          callSiteTree(atDeclaration, calleeThisType, constructorElt, null, node.getArguments());
      if (denotedTree != null && isNewObjectTree(denotedTree)) {
        // The expression denotes an object that this call site allocates, so no caller can observe
        // a modification of it.  The constructor may still modify the object's enclosing
        // instances.
        List<JavaExpression> enclosing =
            enclosingInstancesOfFreshValue(denotedTree, null, node, constructorElt);
        if (enclosing == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        result.addAll(enclosing);
        continue;
      }
      // `atDeclaration` does not mention the object under construction.
      JavaExpression calleeThis = new ThisReference(calleeThisType);
      List<JavaExpression> arguments =
          argumentsFromTrees(constructorElt, node, node.getArguments());
      JavaExpression atCallSite =
          replaceThisAndParameters(
              atDeclaration, calleeThisType, calleeThis, enclosingInstance, arguments);
      result.add(atCallSite);
      // The exemption of the new object does not extend to the enclosing instances of an argument,
      // as in `new Editor(this)` in a constructor, where `Editor`'s constructor may modify its
      // argument.
      List<JavaExpression> enclosing =
          enclosingInstancesAtObjectUnderConstruction(
              atDeclaration, calleeThisType, calleeThis, arguments, node, constructorElt);
      if (enclosing == null) {
        // The error has been reported.
        return Collections.emptyList();
      }
      result.addAll(enclosing);
      enclosing = enclosingInstancesOfFreshValue(denotedTree, atCallSite, node, constructorElt);
      if (enclosing == null) {
        // The error has been reported.
        return Collections.emptyList();
      }
      result.addAll(enclosing);
    }
    return result;
  }

  /**
   * Returns a function that maps each enclosing instance, such as {@code Outer.this}, in {@code
   * atDeclaration} to the expression for it at the given {@code new} expression. Returns null if
   * there is no such expression for one of them, or if {@code atDeclaration} mentions the object
   * under construction.
   *
   * <p>For example, for {@code outer.new Inner()}, the function maps {@code Outer.this} to {@code
   * outer}. For {@code new Inner()}, which passes an enclosing instance that the call site does not
   * write (JLS 15.9.2), it maps {@code Outer.this} to {@code this} in the code of {@code Outer},
   * and to {@code Outer.this} in the code of another inner class of {@code Outer}.
   *
   * @param atDeclaration an expression written at the declaration of the constructor
   * @param node a call to the constructor
   * @param calleeThisType the type of the object under construction
   * @return a function from enclosing instances to their expressions at {@code node}, or null
   */
  private @Nullable UnaryOperator<JavaExpression> enclosingInstanceAtCreation(
      JavaExpression atDeclaration, NewClassTree node, TypeMirror calleeThisType) {
    List<ThisReference> thisReferences = thisReferences(atDeclaration);
    if (thisReferences.isEmpty()) {
      return UnaryOperator.identity();
    }
    for (ThisReference thisReference : thisReferences) {
      if (!isPossiblyEnclosingInstance(thisReference.getType(), calleeThisType)) {
        // `atDeclaration` mentions the object under construction.
        return null;
      }
    }
    TypeElement createdClass = TypesUtils.getTypeElement(calleeThisType);
    if (createdClass == null) {
      return null;
    }
    if (createdClass.getNestingKind() == NestingKind.LOCAL
        || createdClass.getNestingKind() == NestingKind.ANONYMOUS) {
      // The call site is within the scope of the local or anonymous class, so an enclosing instance
      // of the class is also `this` or an enclosing instance at the call site.
      return UnaryOperator.identity();
    }
    if (!(createdClass.getEnclosingElement() instanceof TypeElement immediatelyEnclosingClass)) {
      return null;
    }
    ExpressionTree enclosingTree = node.getEnclosingExpression();
    JavaExpression immediatelyEnclosingInstance;
    if (enclosingTree != null) {
      immediatelyEnclosingInstance = expressionFromTree(enclosingTree, thisType);
    } else {
      TypeMirror enclosingType =
          LocalAssignmentScanner.implicitReceiverType(createdClass, thisType);
      if (enclosingType == null) {
        return null;
      }
      immediatelyEnclosingInstance = new ThisReference(enclosingType);
    }
    TypeMirror immediatelyEnclosingType = immediatelyEnclosingClass.asType();
    if (immediatelyEnclosingInstance instanceof ThisReference
        && isSameClass(immediatelyEnclosingInstance.getType(), immediatelyEnclosingType)) {
      // The call site is within the immediately enclosing class, so each enclosing instance is
      // written in the same way there.
      return UnaryOperator.identity();
    }
    for (ThisReference thisReference : thisReferences) {
      if (!isSameClass(thisReference.getType(), immediatelyEnclosingType)) {
        return null;
      }
    }
    return enclosing -> immediatelyEnclosingInstance;
  }

  /**
   * Returns true if the given reference to an enclosing instance of an object that the given {@code
   * new} expression creates denotes an object that the call site also creates: the immediately
   * enclosing instance, given by an enclosing expression that is itself a {@code new} expression,
   * as in {@code (new Outer()).new Inner()}.
   *
   * @param enclosing a reference to an enclosing instance, such as {@code Outer.this}, written at
   *     the declaration of the created class or of one of its constructors
   * @param node a {@code new} expression
   * @param createdType the type of the object that {@code node} creates
   * @return true if {@code enclosing} denotes an object that the call site creates
   */
  private static boolean isEnclosingInstanceCreatedAt(
      ThisReference enclosing, NewClassTree node, TypeMirror createdType) {
    ExpressionTree enclosingTree = node.getEnclosingExpression();
    TypeElement createdClass = TypesUtils.getTypeElement(createdType);
    return enclosingTree != null
        && isNewObjectTree(enclosingTree)
        && createdClass != null
        && createdClass.getNestingKind() == NestingKind.MEMBER
        && createdClass.getEnclosingElement() instanceof TypeElement immediatelyEnclosingClass
        && isSameClass(enclosing.getType(), immediatelyEnclosingClass.asType());
  }

  /**
   * Returns the enclosing instances of the object that the given value denotes, written at the call
   * site, if the value is an object that the code being checked created: a {@code new} expression,
   * or a local variable that {@linkplain #freshLocals always holds} {@code null} or such an object.
   * Returns an empty list otherwise. Returns null, after reporting {@code
   * purity.unknown.sideeffectsonly}, if an enclosing instance cannot be written at the call site.
   *
   * <p>Modifying the object itself is not a side effect that is visible to the caller, but a callee
   * that may modify the object may also modify its enclosing instances, which are reached through
   * it (see {@link #containsAsReceiverSameInstances}) and which might have existed before the call.
   * For example, if {@code Inner.bump()} is annotated {@code @SideEffectsOnly("this")}, then {@code
   * new Inner().bump()} may modify {@code Outer.this}.
   *
   * @param valueTree the tree at the call site that the callee's expression denotes in its
   *     entirety, or null if there is none; see {@link #callSiteTree}
   * @param value the callee's expression, viewpoint-adapted to the call site; it may be null if
   *     {@code valueTree} is a {@code new} expression
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @return the enclosing instances of the object that {@code value} denotes, if the code being
   *     checked created it; or null if one cannot be written at the call site
   */
  private @Nullable List<JavaExpression> enclosingInstancesOfFreshValue(
      @Nullable ExpressionTree valueTree,
      @Nullable JavaExpression value,
      Tree node,
      ExecutableElement invokedElem) {
    if (valueTree != null
        && TreeUtils.withoutParensOrReferenceCasts(valueTree) instanceof NewClassTree creation) {
      return enclosingInstancesOfCreatedObject(creation, false, node, invokedElem);
    }
    if (!(value instanceof LocalVariable localVariable)
        || !freshLocals.contains(localVariable.getElement())) {
      return Collections.emptyList();
    }
    // `freshLocalCreationsReaching` scans the statements that precede the call, so avoid calling it
    // for an object that has no enclosing instance, which is the usual case.
    boolean mightHaveEnclosingInstance = false;
    for (NewClassTree creation :
        freshLocalCreations.getOrDefault(localVariable.getElement(), Collections.emptyList())) {
      if (hasEnclosingInstance(TreeUtils.typeOf(creation))) {
        mightHaveEnclosingInstance = true;
        break;
      }
    }
    if (!mightHaveEnclosingInstance) {
      return Collections.emptyList();
    }
    List<JavaExpression> result = new ArrayList<>(1);
    for (NewClassTree creation :
        freshLocalCreationsReaching(localVariable.getElement(), valueTree, node)) {
      // An enclosing instance that is written in terms of something other than `this` or an
      // effectively final local variable, such as a field or a reassigned local variable, might
      // denote a different object at the call than at the creation.
      List<JavaExpression> enclosing =
          enclosingInstancesOfCreatedObject(creation, true, node, invokedElem);
      if (enclosing == null) {
        return null;
      }
      result.addAll(enclosing);
    }
    return result;
  }

  /**
   * Returns the enclosing instances of the object that the given {@code new} expression creates,
   * written in the code being checked, other than an enclosing instance that the {@code new}
   * expression also {@linkplain #isEnclosingInstanceCreatedAt creates}. Returns null, after
   * reporting {@code purity.unknown.sideeffectsonly}, if one of them cannot be written there.
   *
   * <p>An enclosing instance of a superclass part of the object, such as that of {@code Base} in an
   * object of class {@code Sub extends Base}, is chosen by the constructor of {@code Sub}. If it is
   * {@linkplain #inTermsOfCreatedClass known to be an enclosing instance of the object itself},
   * then the result already contains it. Otherwise, it cannot be written in the code being checked.
   *
   * @param creation a {@code new} expression
   * @param onlyThis true if each enclosing instance must be written as an expression that
   *     {@linkplain #denotesSameObjectThroughout denotes the same object throughout} the code being
   *     checked, such as {@code Outer.this} or an effectively final local variable
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @return the enclosing instances of the object that {@code creation} creates, or null
   */
  private @Nullable List<JavaExpression> enclosingInstancesOfCreatedObject(
      NewClassTree creation, boolean onlyThis, Tree node, ExecutableElement invokedElem) {
    TypeMirror createdType = TreeUtils.typeOf(creation);
    TypeElement createdClass = TypesUtils.getTypeElement(createdType);
    if (createdClass == null) {
      return Collections.emptyList();
    }
    for (TypeMirror superclass = createdClass.getSuperclass();
        superclass instanceof DeclaredType declaredSuperclass;
        superclass = ((TypeElement) declaredSuperclass.asElement()).getSuperclass()) {
      List<TypeMirror> superclassEnclosingTypes = new ArrayList<>(0);
      addEnclosingInstanceTypes(superclass, superclassEnclosingTypes);
      for (TypeMirror enclosingType : superclassEnclosingTypes) {
        if (inTermsOfCreatedClass(new ThisReference(enclosingType), superclass, createdType)
            == null) {
          checker.reportErrorOnce(
              node,
              "purity.unknown.sideeffectsonly",
              ElementUtils.getSimpleDescription(invokedElem));
          return null;
        }
      }
    }
    List<TypeMirror> enclosingTypes = new ArrayList<>(1);
    addEnclosingInstanceTypes(createdType, enclosingTypes);
    List<JavaExpression> result = new ArrayList<>(enclosingTypes.size());
    for (TypeMirror enclosingType : enclosingTypes) {
      ThisReference enclosing = new ThisReference(enclosingType);
      if (isEnclosingInstanceCreatedAt(enclosing, creation, createdType)) {
        // This is the immediately enclosing instance, so `result` is empty, and each farther
        // enclosing instance is an enclosing instance of the new enclosing instance.
        return enclosingInstancesOfNewEnclosingInstance(creation, onlyThis, node, invokedElem);
      }
      UnaryOperator<JavaExpression> enclosingInstance =
          enclosingInstanceAtCreation(enclosing, creation, createdType);
      JavaExpression atCallSite =
          enclosingInstance == null ? null : enclosingInstance.apply(enclosing);
      if (atCallSite == null || (onlyThis && !denotesSameObjectThroughout(atCallSite))) {
        checker.reportErrorOnce(
            node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
        return null;
      }
      result.add(atCallSite);
    }
    return result;
  }

  /**
   * Returns the enclosing instances of the immediately enclosing instance of the object that the
   * given {@code new} expression creates, where the immediately enclosing instance is itself given
   * by a {@code new} expression. Returns null, after reporting {@code
   * purity.unknown.sideeffectsonly}, if one of them cannot be written in the code being checked.
   *
   * <p>For example, for {@code (new Middle()).new Inner()}, the result is the enclosing instances
   * of the new {@code Middle}. No caller can observe a modification of the new {@code Middle}, but
   * a callee that may modify it may also modify its enclosing instances, which might have existed
   * before the call.
   *
   * @param creation a {@code new} expression for which {@link #isEnclosingInstanceCreatedAt}
   *     returns true
   * @param onlyThis true if each enclosing instance must be written as an expression that
   *     {@linkplain #denotesSameObjectThroughout denotes the same object throughout} the code being
   *     checked
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @return the enclosing instances of the new immediately enclosing instance, or null
   */
  private @Nullable List<JavaExpression> enclosingInstancesOfNewEnclosingInstance(
      NewClassTree creation, boolean onlyThis, Tree node, ExecutableElement invokedElem) {
    ExpressionTree enclosingTree = creation.getEnclosingExpression();
    if (enclosingTree != null
        && TreeUtils.withoutParensOrReferenceCasts(enclosingTree)
            instanceof NewClassTree enclosingCreation) {
      return enclosingInstancesOfCreatedObject(enclosingCreation, onlyThis, node, invokedElem);
    }
    return Collections.emptyList();
  }

  /**
   * Returns true if the given expression denotes the same object everywhere in the code being
   * checked: {@code this}, a qualified {@code this} such as {@code Outer.this}, or an effectively
   * final local variable or formal parameter, as {@code owner} is in {@code Inner i = owner.new
   * Inner(); i.bump();}.
   *
   * @param expr an expression
   * @return true if {@code expr} denotes the same object everywhere in the code being checked
   */
  private static boolean denotesSameObjectThroughout(JavaExpression expr) {
    return expr instanceof ThisReference
        || (expr instanceof LocalVariable localVariable
            && ElementUtils.isEffectivelyFinal(localVariable.getElement()));
  }

  /**
   * Returns the {@code new} expressions, one of which created the receiver of a call, if the
   * receiver is an object that the code being checked created: a {@code new} expression, or a local
   * variable that {@linkplain #freshLocals always holds} {@code null} or such an object. Returns
   * null otherwise.
   *
   * @param receiverTree the receiver at the call site, or null if there is none
   * @param receiver the receiver of the call, or null if it is an object that no caller can refer
   *     to
   * @param node the call site
   * @return the {@code new} expressions that might have created the receiver, or null if the
   *     receiver is not an object that the code being checked created
   */
  private @Nullable List<NewClassTree> freshReceiverCreations(
      @Nullable ExpressionTree receiverTree, @Nullable JavaExpression receiver, Tree node) {
    if (receiverTree != null
        && TreeUtils.withoutParensOrReferenceCasts(receiverTree) instanceof NewClassTree nct) {
      return Collections.singletonList(nct);
    }
    if (receiver instanceof LocalVariable localVariable
        && freshLocals.contains(localVariable.getElement())) {
      return freshLocalCreationsReaching(localVariable.getElement(), receiverTree, node);
    }
    return null;
  }

  /**
   * Returns the {@code new} expressions for objects whose values the given local variable might
   * hold at the given call.
   *
   * <p>An assignment that appears after the call in the source code cannot affect the call, unless
   * a loop contains both, because only a loop transfers control backward. An assignment cannot
   * affect the call either if a later assignment always overwrites it before the call: that is, if
   * the later assignment is a statement of a block, and a subsequent statement of the same block
   * contains the call. The result is an overapproximation: it includes every other assignment to
   * the variable, even one that is overwritten in both branches of an {@code if} statement.
   *
   * <p>Java evaluates the receiver and the arguments of a call from left to right. So an assignment
   * in a later argument does not affect the value of the receiver or of an earlier argument, unless
   * a loop contains the call. For example, the receiver of {@code v.m(v = new C())} is the value
   * that {@code v} held before the assignment.
   *
   * <p>An enhanced {@code for} loop evaluates its expression, and calls {@code iterator()} on the
   * result, once, before its first iteration. So an assignment in the body of the loop does not
   * affect those calls, unless an enclosing loop executes the whole statement again.
   *
   * @param local a local variable in {@link #freshLocals}
   * @param use the receiver or argument of the call whose value is that of {@code local}, or null
   *     if it is not known, in which case every assignment within {@code node} is included
   * @param node the call site, which is the leaf of the current path or a child of that leaf. If it
   *     is an enhanced {@code for} loop, the call is the implicit call to {@code iterator()}.
   * @return the {@code new} expressions whose values {@code local} might hold at {@code node}
   */
  private List<NewClassTree> freshLocalCreationsReaching(
      VariableElement local, @Nullable ExpressionTree use, Tree node) {
    List<NewClassTree> creations = freshLocalCreations.getOrDefault(local, Collections.emptyList());
    TreePath path = getCurrentPath();
    if (path == null || creations.isEmpty()) {
      return creations;
    }
    CompilationUnitTree root = path.getCompilationUnit();
    SourcePositions positions = checker.getTypeFactory().getTreeUtils().getSourcePositions();
    // The tree after whose evaluation the call occurs.
    Tree evaluated = node instanceof EnhancedForLoopTree loop ? loop.getExpression() : node;
    // The position after which an assignment does not affect the value that the call uses, unless a
    // loop contains the call.
    long useEnd = positions.getEndPosition(root, use == null ? evaluated : use);
    if (useEnd == Diagnostic.NOPOS) {
      return creations;
    }
    // The start of the last assignment to `local` that is always executed before `node`, or
    // `Diagnostic.NOPOS` if none is found.  An assignment before that position cannot reach `node`.
    long reachingStart = Diagnostic.NOPOS;
    // The end of the outermost loop that contains `node` and that might execute again without
    // executing the declaration of `local`, or the assignment at `reachingStart`, again; or
    // `useEnd` if there is no such loop.  An assignment before that position might reach `node`.
    long reachingEnd = useEnd;
    // The child of `p` that is or contains `evaluated`.
    Tree child = evaluated;
    for (TreePath p = path; p != null; p = p.getParentPath()) {
      Tree tree = p.getLeaf();
      if (tree instanceof MethodTree
          || tree instanceof ClassTree
          || tree instanceof LambdaExpressionTree) {
        break;
      }
      if (tree instanceof BlockTree block) {
        StatementTree overwriting = lastAssignmentBefore(block, child, local);
        if (overwriting != null) {
          reachingStart = positions.getStartPosition(root, overwriting);
          break;
        }
        if (declaresLocal(block, local)) {
          break;
        }
      }
      // An enhanced `for` loop evaluates its expression only once.
      @SuppressWarnings("interning:not.interned") // is `child` this occurrence of the expression?
      boolean isLoopExpression =
          tree instanceof EnhancedForLoopTree enhancedFor && enhancedFor.getExpression() == child;
      child = tree;
      if (tree instanceof ForLoopTree
          || (tree instanceof EnhancedForLoopTree && !isLoopExpression)
          || tree instanceof WhileLoopTree
          || tree instanceof DoWhileLoopTree) {
        long loopEnd = positions.getEndPosition(root, tree);
        if (loopEnd == Diagnostic.NOPOS) {
          return creations;
        }
        reachingEnd = Math.max(reachingEnd, loopEnd);
      }
    }
    List<NewClassTree> result = new ArrayList<>(creations.size());
    for (NewClassTree creation : creations) {
      long creationStart = positions.getStartPosition(root, creation);
      if (creationStart == Diagnostic.NOPOS
          || ((reachingStart == Diagnostic.NOPOS || creationStart >= reachingStart)
              && creationStart < reachingEnd)) {
        result.add(creation);
      }
    }
    return result;
  }

  /**
   * Returns the last statement of the given block that precedes the given statement and that is an
   * assignment to the given local variable, or null if there is none. An assignment that is nested
   * within another statement, such as an {@code if} statement, is disregarded because it might not
   * be executed. A declaration of the local variable is not an assignment.
   *
   * @param block a block
   * @param statement a statement of {@code block}
   * @param local a local variable
   * @return the last assignment to {@code local} in {@code block} before {@code statement}, or null
   */
  private static @Nullable StatementTree lastAssignmentBefore(
      BlockTree block, @FindDistinct Tree statement, VariableElement local) {
    StatementTree result = null;
    for (StatementTree s : block.getStatements()) {
      if (s == statement) {
        return result;
      }
      if (s instanceof ExpressionStatementTree expressionStatement
          && TreeUtils.withoutParens(expressionStatement.getExpression())
              instanceof AssignmentTree assignment
          && local.equals(TreeUtils.elementFromTree(assignment.getVariable()))) {
        result = s;
      }
    }
    // `statement` is not a statement of `block`.
    return null;
  }

  /**
   * Returns true if a statement of the given block, other than one nested within another statement,
   * declares the given local variable.
   *
   * @param block a block
   * @param local a local variable
   * @return true if a statement of {@code block} declares {@code local}
   */
  private static boolean declaresLocal(BlockTree block, VariableElement local) {
    for (StatementTree statement : block.getStatements()) {
      if (statement instanceof VariableTree variable
          && local.equals(TreeUtils.elementFromDeclaration(variable))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns {@code atDeclaration}, which mentions an enclosing instance of the callee's class, such
   * as {@code Outer.this}, viewpoint-adapted to a call whose receiver is an object that one of the
   * given {@code new} expressions created. Returns null, after reporting {@code
   * purity.unknown.sideeffectsonly}, if it cannot be written at the call site.
   *
   * <p>No expression at the call site denotes the receiver, but one may denote its enclosing
   * instance, which the {@code new} expression determines; see {@link
   * #enclosingInstanceAtCreation}. For example, if {@code Inner.bumpOuter()} is annotated
   * {@code @SideEffectsOnly("Outer.this")}, then in the code of {@code Outer}, {@code new
   * Inner().bumpOuter()} may modify {@code this}. If the new object's class is a subclass of the
   * callee's class, then a constructor chose the enclosing instance of the callee's part of the
   * object. If it cannot be {@linkplain #inTermsOfCreatedClass written in terms of the enclosing
   * instances of the object itself}, then the result is null. The result is null as well if {@code
   * atDeclaration} also mentions the receiver itself, as {@code this.pick(Outer.this)} does.
   *
   * <p>An enclosing instance that the {@code new} expression also {@linkplain
   * #isEnclosingInstanceCreatedAt creates} is omitted from the result, but its own enclosing
   * instances are included.
   *
   * @param atDeclaration an expression written at the declaration of the callee, normalized by
   *     {@link #normalizeCalleeSideEffectsOnlyExpression}
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}
   * @param creations the {@code new} expressions, one of which created the receiver
   * @param onlyThis true if each enclosing instance must be written as an expression that
   *     {@linkplain #denotesSameObjectThroughout denotes the same object throughout} the code being
   *     checked, because a {@code new} expression might have been evaluated earlier than the call
   * @param arguments the arguments of the call
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method; used for diagnostics
   * @return the expression, written at the call site, once for each of {@code creations}; or null
   */
  private @Nullable List<JavaExpression> atFreshReceiver(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      List<NewClassTree> creations,
      boolean onlyThis,
      List<JavaExpression> arguments,
      Tree node,
      ExecutableElement invokedElem) {
    List<JavaExpression> result = new ArrayList<>(creations.size());
    for (NewClassTree creation : creations) {
      TypeMirror createdType = TreeUtils.typeOf(creation);
      UnaryOperator<JavaExpression> enclosingInstance = null;
      JavaExpression atCreatedClass =
          inTermsOfCreatedClass(atDeclaration, calleeThisType, createdType);
      if (atCreatedClass != null) {
        if (atCreatedClass instanceof ThisReference thisReference
            && isEnclosingInstanceCreatedAt(thisReference, creation, createdType)) {
          // The enclosing instance is new too, as in `(new Outer()).new Inner()`.  Its own
          // enclosing instances might not be.
          List<JavaExpression> farther =
              enclosingInstancesOfNewEnclosingInstance(creation, onlyThis, node, invokedElem);
          if (farther == null) {
            // The error has been reported.
            return null;
          }
          result.addAll(farther);
          continue;
        }
        enclosingInstance = enclosingInstanceAtCreation(atCreatedClass, creation, createdType);
      }
      boolean stable = true;
      if (atCreatedClass != null && enclosingInstance != null && onlyThis) {
        for (ThisReference thisReference : thisReferences(atCreatedClass)) {
          if (!denotesSameObjectThroughout(enclosingInstance.apply(thisReference))) {
            stable = false;
            break;
          }
        }
      }
      if (atCreatedClass == null || enclosingInstance == null || !stable) {
        checker.reportErrorOnce(
            node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
        return null;
      }
      // `atCreatedClass` does not mention the receiver, so the replacement for it is not used.
      JavaExpression atCallSite =
          replaceThisAndParameters(
              atCreatedClass,
              createdType,
              new ThisReference(createdType),
              enclosingInstance,
              arguments);
      result.add(atCallSite);
      List<JavaExpression> enclosing =
          enclosingInstancesOfFreshValue(null, atCallSite, node, invokedElem);
      if (enclosing == null) {
        // The error has been reported.
        return null;
      }
      result.addAll(enclosing);
    }
    return result;
  }

  /**
   * Returns {@code atDeclaration}, which mentions an enclosing instance of the class {@code
   * partType}, written in the code of {@code createdType}, for an object of class {@code
   * createdType}. Returns null if it cannot be written there, or if {@code atDeclaration} mentions
   * {@code this} itself.
   *
   * <p>If the {@code partType} part of the object {@linkplain #partHasSameEnclosingInstances has
   * the same enclosing instances} as the object itself, then the result is {@code atDeclaration}.
   * Otherwise, the immediately enclosing instance of the part might be that of the object, but
   * under a different name. In {@code class Owner { class Parent {} }} and {@code class Derived
   * extends Owner { class Child extends Parent {} }}, the {@code Parent} part of a {@code Child}
   * has the enclosing instance {@code Derived.this}, which the code of {@code Parent} calls {@code
   * Owner.this}. Then the result mentions {@code Derived.this}.
   *
   * @param atDeclaration an expression written in the code of {@code partType}
   * @param partType the type of a superclass of {@code createdType}, or {@code createdType} itself
   * @param createdType the type of an object
   * @return the expression, written in the code of {@code createdType}, or null
   */
  private @Nullable JavaExpression inTermsOfCreatedClass(
      JavaExpression atDeclaration, TypeMirror partType, TypeMirror createdType) {
    if (mentionsOwnThis(atDeclaration, partType)) {
      return null;
    }
    if (partHasSameEnclosingInstances(createdType, partType)) {
      return atDeclaration;
    }
    TypeElement createdClass = TypesUtils.getTypeElement(createdType);
    TypeElement partClass = TypesUtils.getTypeElement(partType);
    if (createdClass == null
        || partClass == null
        || !(partClass.getEnclosingElement() instanceof TypeElement partEnclosingClass)
        || !partHasSameImmediatelyEnclosingInstance(
            createdClass, partClass, checker.getTypeFactory())) {
      return null;
    }
    TypeElement createdEnclosingClass =
        LocalAssignmentScanner.immediatelyEnclosingInstanceClass(createdClass);
    if (createdEnclosingClass == null) {
      return null;
    }
    for (ThisReference thisReference : thisReferences(atDeclaration)) {
      if (!isSameClass(thisReference.getType(), partEnclosingClass.asType())) {
        // A farther enclosing instance of the part.
        return null;
      }
    }
    // `atDeclaration` mentions no `this` other than the immediately enclosing instance.
    JavaExpression createdEnclosingInstance = new ThisReference(createdEnclosingClass.asType());
    return new JavaExpressionConverter() {
      @Override
      protected JavaExpression visitThisReference(ThisReference thisExpr, Void unused) {
        return createdEnclosingInstance;
      }
    }.convert(atDeclaration);
  }

  /**
   * Returns true if the {@code partClass} part of an object of class {@code createdClass} is known
   * to have the same immediately enclosing instance as the object itself, even if the two classes
   * have different immediately enclosing classes.
   *
   * @param createdClass the class of an object
   * @param partClass a class
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return true if {@code partClass} is a superclass of {@code createdClass}, and its part of the
   *     object is known to have the same immediately enclosing instance as the object itself
   */
  private static boolean partHasSameImmediatelyEnclosingInstance(
      TypeElement createdClass, TypeElement partClass, AnnotatedTypeFactory atypeFactory) {
    for (TypeElement c = createdClass; !c.equals(partClass); ) {
      TypeElement enclosingClass = LocalAssignmentScanner.immediatelyEnclosingInstanceClass(c);
      if (enclosingClass == null
          || !(c.getSuperclass() instanceof DeclaredType declaredSuperclass)
          || !(declaredSuperclass.asElement() instanceof TypeElement superclass)
          || superclass.getNestingKind() != NestingKind.MEMBER
          || ElementUtils.isStatic(superclass)
          || !(atypeFactory.declarationFromElement(c) instanceof ClassTree classTree)
          || !everyConstructorPasses(classTree, c, superclass, enclosingClass)) {
        return false;
      }
      c = superclass;
    }
    return true;
  }

  /**
   * Returns true if the {@code partType} part of an object of class {@code createdType} is known to
   * have the same enclosing instances as the object itself: the classes are the same, or every
   * constructor of {@code createdType}, and of each class between the two, {@linkplain
   * #passesOwnEnclosingInstance passes on} the enclosing instance.
   *
   * @param createdType the type of an object
   * @param partType the type of a superclass of {@code createdType}, or {@code createdType} itself
   * @return true if the {@code partType} part of the object is known to have the same enclosing
   *     instances as the object itself
   */
  private boolean partHasSameEnclosingInstances(TypeMirror createdType, TypeMirror partType) {
    TypeElement createdClass = TypesUtils.getTypeElement(createdType);
    TypeElement partClass = TypesUtils.getTypeElement(partType);
    return createdClass != null
        && partClass != null
        && mostDerivedClassWithSameEnclosingInstances(
                partClass, createdClass, checker.getTypeFactory())
            .equals(createdClass);
  }

  /**
   * Returns true if the given expression contains a reference to {@code this} itself, as opposed to
   * an enclosing instance such as {@code Outer.this}.
   *
   * @param expr an expression
   * @param exprThisType the type of {@code this} in {@code expr}
   * @return true if {@code expr} contains a reference to {@code this} itself
   */
  private static boolean mentionsOwnThis(JavaExpression expr, TypeMirror exprThisType) {
    for (ThisReference thisReference : thisReferences(expr)) {
      if (!isPossiblyEnclosingInstance(thisReference.getType(), exprThisType)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given expression is a side-effected expression beyond what is listed in the
   * {@link SideEffectsOnly} annotation. That is, all of the following hold:
   *
   * <ul>
   *   <li>The expression's value is modifiable by other code.
   *   <li>The expression is not {@linkplain #isFreshlyAllocated null or an object that the method
   *       being checked created}.
   *   <li>Modification to the expression is not {@linkplain #sideEffectsOnlyPermitsModification
   *       permitted} by the {@link SideEffectsOnly} annotation.
   * </ul>
   *
   * <p>Use this for an expression whose <em>value</em> is mutated, such as an expression that a
   * callee modifies (e.g., one of the arguments). For an expression that is <em>assigned to</em>,
   * use {@link #isDisallowedAssignmentTarget}.
   *
   * @param expr the expression to check for side-effecting
   * @return true if the given expression is a side-effected expression beyond what is listed in the
   *     {@link SideEffectsOnly} annotation
   */
  protected boolean isDisallowedSideEffectedExpression(JavaExpression expr) {
    return expr.isModifiableByOtherCode()
        && !isFreshlyAllocated(expr)
        && !sideEffectsOnlyPermitsModification(expr);
  }

  /**
   * Returns true if assigning to the given expression is a side effect beyond what is listed in the
   * {@link SideEffectsOnly} annotation. That is, all of the following hold:
   *
   * <ul>
   *   <li>The expression is assignable by other code; equivalently, the assignment is visible
   *       outside the method being checked. (Assigning to a local variable is not.)
   *   <li>The expression is not {@linkplain #isPartOfFreshlyAllocated part of an object that the
   *       method being checked created}.
   *   <li>Modification to the expression is not {@linkplain #sideEffectsOnlyPermitsModification
   *       permitted} by the {@link SideEffectsOnly} annotation.
   * </ul>
   *
   * @param expr the expression that is assigned to
   * @return true if assigning to the given expression is a side effect beyond what is listed in the
   *     {@link SideEffectsOnly} annotation
   */
  protected boolean isDisallowedAssignmentTarget(JavaExpression expr) {
    return expr.isAssignableByOtherCode()
        && !isPartOfFreshlyAllocated(expr)
        && !sideEffectsOnlyPermitsModification(expr);
  }

  /**
   * Returns true if the given expression always evaluates to {@code null} or to an object that the
   * method being checked created: an array creation expression, or a local variable that always
   * holds {@code null} or such an object. The object did not exist before the call, so modifying it
   * is not a side effect that is visible to the caller.
   *
   * <p>If the object escapes -- if the method stores it into pre-existing state -- then that store
   * is itself a side effect, which is reported unless the annotation covers it. If it is covered,
   * then so is every modification of the object, because the object is then reached through a
   * listed expression.
   *
   * <p>A {@code new} expression for an object, rather than for an array, has no {@link
   * JavaExpression} representation; see {@link #isNewObjectTree}.
   *
   * @param expr an expression
   * @return true if the given expression evaluates to {@code null} or to an object that this method
   *     created
   */
  protected boolean isFreshlyAllocated(JavaExpression expr) {
    if (expr instanceof ArrayCreation) {
      // The expression is an array that the code being checked creates: either a `new` expression
      // for an array, or the array that a call site builds out of the arguments to a varargs
      // formal parameter.
      return true;
    }
    return expr instanceof LocalVariable localVariable
        && freshLocals.contains(localVariable.getElement());
  }

  /**
   * Returns true if the given expression is a field or an array element of an object that the
   * method being checked created. Assigning to it is not visible to the caller.
   *
   * <p>Only the object's own fields and elements qualify. A field of a field does not: {@code
   * fresh.f} might be an object that existed before the call, so assigning to {@code fresh.f.g} is
   * visible to the caller. Nor does a static field, even if it is accessed through such an object,
   * as in {@code fresh.staticField}: it is not part of any object.
   *
   * @param expr an expression
   * @return true if the given expression is a field or array element of an object that this method
   *     created
   */
  protected boolean isPartOfFreshlyAllocated(JavaExpression expr) {
    if (expr instanceof FieldAccess fieldAccess) {
      return !fieldAccess.isStatic() && isFreshlyAllocated(fieldAccess.getReceiver());
    } else if (expr instanceof ArrayAccess arrayAccess) {
      return isFreshlyAllocated(arrayAccess.getArray());
    } else {
      return false;
    }
  }

  /**
   * Returns true if the given expression is listed in the {@link SideEffectsOnly} annotation of the
   * method being checked or is reached through one of the listed expressions or through a local
   * variable in {@link #sideEffectsOnlyLocals}.
   *
   * <p>A static field is not reached through any expression other than its declaring class, even if
   * it is written as {@code p.staticField}: it is not part of any object.
   *
   * @param expr the expression to look for
   * @return true if modifications to the given expression are permitted by the {@link
   *     SideEffectsOnly} annotation
   */
  protected boolean sideEffectsOnlyPermitsModification(JavaExpression expr) {
    return permitsModification(
        expr,
        sideEffectsOnlyExpressionsFromAnnotation,
        sideEffectsOnlyLocals,
        checker.getTypeFactory(),
        thisType,
        thisCoversEnclosingInstances,
        representatives);
  }

  /**
   * Returns true if the given expression is one of the given expressions or local variables, or is
   * reached through one of them.
   *
   * @param expr the expression to look for
   * @param seOnlyExpressions expressions from a {@link SideEffectsOnly} annotation
   * @param sideEffectsOnlyLocals local variables that always hold the value of an expression that
   *     {@code seOnlyExpressions} permits to be side-effected
   * @param atypeFactory the type factory, for determining which methods are side-effect-free
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param thisCoversEnclosingInstances true if a permitted {@code this} also permits modification
   *     of each enclosing instance
   * @param representatives a cache for {@link #canonicalize}
   * @return true if the given expressions or local variables permit modification of the given
   *     expression
   */
  private static boolean permitsModification(
      JavaExpression expr,
      List<JavaExpression> seOnlyExpressions,
      Collection<LocalVariable> sideEffectsOnlyLocals,
      AnnotatedTypeFactory atypeFactory,
      TypeMirror thisType,
      boolean thisCoversEnclosingInstances,
      Map<IPair<ExecutableElement, TypeElement>, ExecutableElement> representatives) {
    JavaExpression canonicalExpr = canonicalize(expr, thisType, atypeFactory, representatives);
    for (JavaExpression seOnlyExpression : seOnlyExpressions) {
      if (canonicalExpr.containsAsReceiver(atypeFactory, seOnlyExpression)
          && containsAsReceiverSameInstances(
              canonicalExpr, seOnlyExpression, thisType, thisCoversEnclosingInstances)) {
        return true;
      }
    }
    for (LocalVariable sideEffectsOnlyLocal : sideEffectsOnlyLocals) {
      if (canonicalExpr.containsAsReceiver(atypeFactory, sideEffectsOnlyLocal)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if {@code expr} or one of its receivers, in the sense of {@link
   * JavaExpression#containsAsReceiver}, is syntactically equal to {@code seOnlyExpression} and
   * every {@code this} reference in it denotes the same object as the corresponding one in {@code
   * seOnlyExpression}. {@link ThisReference#syntacticEquals} does not distinguish {@code this} from
   * an enclosing instance such as {@code Outer.this}, so {@link JavaExpression#containsAsReceiver}
   * treats {@code Outer.this.f} as reached through {@code this}, and treats {@code this.pick(this)}
   * as reached through {@code this.pick(Outer.this)}. This method distinguishes them by the types
   * of the {@link ThisReference}s, including those in the receivers, indices, and arguments of the
   * matched expression.
   *
   * <p>An enclosing instance is reached through {@code this}: the compiler stores it in a field of
   * {@code this}, so {@code Outer.this.f} is {@code this.this$0.f}. Therefore, if {@code
   * seOnlyExpression} is {@code this} and {@code thisCoversEnclosingInstances} is true, then this
   * method returns true for {@code Outer.this} and for every expression reached through it. For
   * example, {@code @SideEffectsOnly("this")} on {@code remove()} of an iterator that is an inner
   * class of a collection permits {@code remove()} to modify the collection. The converse does not
   * hold: {@code this} is not reached through {@code Outer.this}, and {@code Outer.this.f} is not
   * reached through {@code this.f}.
   *
   * <p>Likewise, a farther enclosing instance is reached through a nearer one: if {@code
   * seOnlyExpression} is {@code Middle.this}, and {@code Middle} is an inner class of {@code
   * Outer}, then this method returns true for {@code Outer.this}. This does not depend on {@code
   * thisCoversEnclosingInstances}, because {@code Middle.this} is not the object under
   * construction.
   *
   * @param expr an expression
   * @param seOnlyExpression an expression that {@code expr} contains as a receiver
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param thisCoversEnclosingInstances true if a permitted {@code this} also permits modification
   *     of each enclosing instance
   * @return true if {@code expr} contains {@code seOnlyExpression} as a receiver, with every {@code
   *     this} reference denoting the same object
   */
  static boolean containsAsReceiverSameInstances(
      JavaExpression expr,
      JavaExpression seOnlyExpression,
      TypeMirror thisType,
      boolean thisCoversEnclosingInstances) {
    List<ThisReference> seOnlyThisReferences = thisReferences(seOnlyExpression);
    // True if `seOnlyExpression` is `this`.
    boolean seOnlyIsThis =
        seOnlyExpression instanceof ThisReference seOnlyThis && denotesThis(seOnlyThis, thisType);
    JavaExpression e = expr;
    while (true) {
      if (seOnlyIsThis && thisCoversEnclosingInstances && e instanceof ThisReference) {
        // `e` is `this` or an enclosing instance, which is reached through `this`.
        return true;
      }
      if (!seOnlyIsThis
          && seOnlyExpression instanceof ThisReference seOnlyEnclosing
          && e instanceof ThisReference eThis
          && !denotesThis(eThis, thisType)
          && isEnclosingInstanceOf(eThis, seOnlyEnclosing)) {
        // `e` is a farther enclosing instance, which is reached through the permitted one.
        return true;
      }
      if (e.syntacticEquals(seOnlyExpression)
          && sameInstances(thisReferences(e), seOnlyThisReferences, thisType)) {
        return true;
      }
      if (e instanceof FieldAccess fieldAccess) {
        e = fieldAccess.getReceiver();
      } else if (e instanceof ArrayAccess arrayAccess) {
        e = arrayAccess.getArray();
      } else if (e instanceof MethodCall methodCall) {
        e = methodCall.getReceiver();
      } else if (e instanceof SuperReference) {
        // A `super` that remains is the receiver of a call such as `super.m()`.  It denotes the
        // current instance.
        return seOnlyIsThis || seOnlyExpression instanceof SuperReference;
      } else {
        return false;
      }
    }
  }

  /**
   * Returns the {@link ThisReference}s in the given expression, in a fixed traversal order. Two
   * syntactically equal expressions yield lists of the same length, whose corresponding elements
   * are at corresponding positions.
   *
   * @param expr an expression
   * @return the {@link ThisReference}s in {@code expr}
   */
  private static List<ThisReference> thisReferences(JavaExpression expr) {
    List<ThisReference> result = new ArrayList<>(1);
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitThisReference(ThisReference thisExpr, Void unused) {
        result.add(thisExpr);
        return null;
      }
    }.scan(expr, null);
    return result;
  }

  /**
   * Returns true if each {@link ThisReference} in the first list denotes the same object as the
   * corresponding one in the second list.
   *
   * @param thisReferences1 {@link ThisReference}s
   * @param thisReferences2 {@link ThisReference}s
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @return true if the corresponding {@link ThisReference}s denote the same objects
   */
  private static boolean sameInstances(
      List<ThisReference> thisReferences1,
      List<ThisReference> thisReferences2,
      TypeMirror thisType) {
    if (thisReferences1.size() != thisReferences2.size()) {
      return false;
    }
    for (int i = 0; i < thisReferences1.size(); i++) {
      if (!sameInstance(thisReferences1.get(i), thisReferences2.get(i), thisType)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the given {@code this} references denote the same object: both denote {@code
   * this}, or both denote the enclosing instance of the same class, for the same part of {@code
   * this}; see {@link SuperclassPartEnclosingInstance}.
   *
   * @param thisReference1 a {@link ThisReference}
   * @param thisReference2 a {@link ThisReference}
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @return true if the given {@code this} references denote the same object
   */
  private static boolean sameInstance(
      ThisReference thisReference1, ThisReference thisReference2, TypeMirror thisType) {
    boolean isThis1 = denotesThis(thisReference1, thisType);
    boolean isThis2 = denotesThis(thisReference2, thisType);
    if (isThis1 || isThis2) {
      return isThis1 && isThis2;
    }
    // Neither denotes `this`.  They denote the same enclosing instance if their classes are the
    // same and they are enclosing instances of the same part of `this`.
    return isForSamePart(thisReference1, thisReference2)
        && isSameClass(thisReference1.getType(), thisReference2.getType());
  }

  /**
   * Returns the local variables upon which {@link SideEffectsOnly} permits side-effecting
   * operations.
   *
   * <p>For example, given {@code @SideEffectsOnly("this")}, then {@code cur} is in the result for
   * {@code Node cur = this.head; ... cur = cur.next;}: {@code this.head} is reached through {@code
   * this}, and {@code cur.next} is reached through {@code cur}.
   *
   * <p>A write through such a local variable is treated like a write through the expression that is
   * assigned to it. In particular, if the annotation lists {@code items[index]} and the method
   * reassigns {@code index}, then neither {@code items[index].n++} nor {@code Item item =
   * items[index]; item.n++;} is reported, though each might modify a different element than the
   * annotation denotes.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param seOnlyExpressions expressions from a {@link SideEffectsOnly} annotation
   * @param atypeFactory the type factory, for determining which methods are side-effect-free
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param thisCoversEnclosingInstances true if a permitted {@code this} also permits modification
   *     of each enclosing instance
   * @param representatives a cache for {@link #canonicalize}
   * @return the local variables that always hold the value of an expression that {@code
   *     seOnlyExpressions} permits to be side-effected
   */
  private static List<LocalVariable> sideEffectsOnlyLocals(
      LocalAssignmentScanner localAssignments,
      List<JavaExpression> seOnlyExpressions,
      AnnotatedTypeFactory atypeFactory,
      TypeMirror thisType,
      boolean thisCoversEnclosingInstances,
      Map<IPair<ExecutableElement, TypeElement>, ExecutableElement> representatives) {
    // A candidate is a local variable whose every assignment is a simple assignment or
    // initializer, as opposed to a compound assignment such as `x += 1` or the variable of an
    // enhanced `for` loop.
    // Maps each candidate local variable to the values that are assigned to it.
    Map<LocalVariable, List<JavaExpression>> candidates = new HashMap<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.assignedValues.entrySet()) {
      VariableElement local = entry.getKey();
      if (localAssignments.otherwiseAssigned.contains(local)) {
        continue;
      }
      List<JavaExpression> values = new ArrayList<>(entry.getValue().size());
      for (ExpressionTree value : entry.getValue()) {
        addPossibleValues(value, values, thisType);
      }
      candidates.put(new LocalVariable(local), values);
    }

    // Start with every candidate, and repeatedly remove any local variable that is assigned a
    // value that the current set does not permit.  The result is sound because Java's definite
    // assignment rules ensure that every local variable that a value mentions has already been
    // assigned, so by induction over the execution it holds a permitted value.
    //
    // Removing a local variable can make a value not permitted only if the value mentions that
    // local variable, so only the local variables that are assigned such a value are rechecked.
    // Maps each candidate to the candidates that are assigned a value that mentions it.
    Map<LocalVariable, Set<LocalVariable>> dependents = new HashMap<>(candidates.size());
    for (Map.Entry<LocalVariable, List<JavaExpression>> entry : candidates.entrySet()) {
      for (JavaExpression value : entry.getValue()) {
        for (LocalVariable mentioned : localVariables(value)) {
          if (candidates.containsKey(mentioned)) {
            dependents.computeIfAbsent(mentioned, k -> new HashSet<>(1)).add(entry.getKey());
          }
        }
      }
    }
    // A live view: removing a candidate from `candidates` removes it from `remaining`.
    Set<LocalVariable> remaining = candidates.keySet();
    // The candidates to check, each at most once at a time.
    ArrayDeque<LocalVariable> worklist = new ArrayDeque<>(remaining);
    Set<LocalVariable> inWorklist = new HashSet<>(remaining);
    while (!worklist.isEmpty()) {
      LocalVariable local = worklist.remove();
      inWorklist.remove(local);
      List<JavaExpression> values = candidates.get(local);
      if (values == null) {
        // The local variable was removed after it was added to the worklist.
        continue;
      }
      for (JavaExpression value : values) {
        if (!permitsModification(
            value,
            seOnlyExpressions,
            remaining,
            atypeFactory,
            thisType,
            thisCoversEnclosingInstances,
            representatives)) {
          candidates.remove(local);
          for (LocalVariable dependent : dependents.getOrDefault(local, Collections.emptySet())) {
            if (candidates.containsKey(dependent) && inWorklist.add(dependent)) {
              worklist.add(dependent);
            }
          }
          break;
        }
      }
    }
    return new ArrayList<>(remaining);
  }

  /**
   * Returns the local variables that the given expression mentions.
   *
   * @param expr an expression
   * @return the local variables in {@code expr}
   */
  private static List<LocalVariable> localVariables(JavaExpression expr) {
    List<LocalVariable> result = new ArrayList<>(1);
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitLocalVariable(LocalVariable localVarExpr, Void unused) {
        result.add(localVarExpr);
        return null;
      }
    }.scan(expr, null);
    return result;
  }

  /**
   * Adds to {@code values} the expressions that the given tree might evaluate to: for a conditional
   * expression, those of both branches; for an assignment expression, those of its right-hand side;
   * for a {@code switch} expression, those of its {@linkplain #switchResults results}; for an
   * access to an instance field, the field of each value that the receiver might evaluate to, as
   * {@code this.left.f} and {@code this.right.f} are for {@code (flag ? this.left : this.right).f};
   * likewise for an array access, the element of each value that the array might evaluate to; for
   * the {@code null} literal, nothing; and otherwise the tree itself, without enclosing parentheses
   * and reference casts, and without reference casts on the arrays and receivers that it accesses
   * (see {@link #expressionFromTree}).
   *
   * <p>The {@code null} literal is omitted because {@code null} has no state to modify: a write
   * through a variable that holds {@code null} throws an exception before it modifies anything. So
   * a local variable that is assigned {@code null} as well as permitted expressions is still in
   * {@link #sideEffectsOnlyLocals}.
   *
   * @param tree an expression tree
   * @param values the list to which to add the expressions
   * @param thisType the type of {@code this} in the code that contains {@code tree}
   */
  private static void addPossibleValues(
      ExpressionTree tree, List<JavaExpression> values, TypeMirror thisType) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (stripped instanceof ConditionalExpressionTree conditional) {
      addPossibleValues(conditional.getTrueExpression(), values, thisType);
      addPossibleValues(conditional.getFalseExpression(), values, thisType);
    } else if (stripped instanceof AssignmentTree assignment) {
      // The value of `x = e` is the value of `e`.  `LocalAssignmentScanner` records the assignment
      // to `x` separately.
      addPossibleValues(assignment.getExpression(), values, thisType);
    } else if (stripped instanceof SwitchExpressionTree switchExpression) {
      for (ExpressionTree result : switchResults(switchExpression)) {
        addPossibleValues(result, values, thisType);
      }
    } else if (stripped instanceof MemberSelectTree memberSelect
        && isInstanceFieldAccess(memberSelect)
        && !(TreeUtils.withoutParens(memberSelect.getExpression())
                instanceof MemberSelectTree receiverSelect
            && receiverSelect.getIdentifier().contentEquals("super"))) {
      // A receiver that is a qualified `super`, as in `Outer.super.f`, is handled by
      // `expressionFromTree` in the last case below.
      // The receiver might be a conditional expression, as in `(flag ? this.left : this.right).f`.
      // The field is read from each value that the receiver might evaluate to.
      List<JavaExpression> receivers = new ArrayList<>(1);
      addPossibleValues(memberSelect.getExpression(), receivers, thisType);
      TypeMirror fieldType = TreeUtils.typeOf(memberSelect);
      VariableElement field = (VariableElement) TreeUtils.elementFromUse(memberSelect);
      for (JavaExpression receiver : receivers) {
        values.add(new FieldAccess(receiver, fieldType, field));
      }
    } else if (stripped instanceof ArrayAccessTree arrayAccess) {
      // Likewise, the array might be a conditional expression, as in
      // `(flag ? this.left : this.right)[0]`.  The element is read from each value that the array
      // might evaluate to, at the same index.
      List<JavaExpression> arrays = new ArrayList<>(1);
      addPossibleValues(arrayAccess.getExpression(), arrays, thisType);
      TypeMirror elementType = TreeUtils.typeOf(arrayAccess);
      JavaExpression index = expressionFromTree(arrayAccess.getIndex(), thisType);
      for (JavaExpression array : arrays) {
        values.add(new ArrayAccess(elementType, array, index));
      }
    } else if (stripped.getKind() != Tree.Kind.NULL_LITERAL) {
      values.add(expressionFromTree(stripped, thisType));
    }
  }

  /**
   * Returns the expressions that the given {@code switch} expression might evaluate to: the
   * expression of each case of the form {@code case L -> e}, and the operand of each {@code yield}
   * statement that belongs to the {@code switch} expression. A {@code yield} statement within a
   * nested {@code switch} expression belongs to that one.
   *
   * @param switchExpression a {@code switch} expression
   * @return the expressions that {@code switchExpression} might evaluate to
   */
  private static List<ExpressionTree> switchResults(SwitchExpressionTree switchExpression) {
    List<ExpressionTree> result = new ArrayList<>(switchExpression.getCases().size());
    TreeScanner<Void, Void> yieldScanner =
        new TreeScanner<Void, Void>() {
          @Override
          public Void visitYield(YieldTree node, Void aVoid) {
            result.add(node.getValue());
            return super.visitYield(node, aVoid);
          }

          @Override
          public Void visitSwitchExpression(SwitchExpressionTree node, Void aVoid) {
            // A `yield` within it belongs to it.  Its selector cannot contain a `yield` statement
            // that belongs to the enclosing `switch` expression.
            return null;
          }

          @Override
          public Void visitLambdaExpression(LambdaExpressionTree node, Void aVoid) {
            return null;
          }

          @Override
          public Void visitClass(ClassTree node, Void aVoid) {
            return null;
          }
        };
    for (CaseTree caseTree : switchExpression.getCases()) {
      if (caseTree.getCaseKind() == CaseTree.CaseKind.RULE
          && caseTree.getBody() instanceof ExpressionTree body) {
        result.add(body);
      } else {
        // A block or a sequence of statements, in which `yield` statements give the result.  A
        // `throw` statement gives no result.
        yieldScanner.scan(caseTree, null);
      }
    }
    return result;
  }

  /**
   * Returns true if the given references to enclosing instances are for the same part of {@code
   * this}; see {@link SuperclassPartEnclosingInstance}.
   *
   * @param enclosing1 a reference to an enclosing instance
   * @param enclosing2 a reference to an enclosing instance
   * @return true if the given references are for the same part of {@code this}
   */
  private static boolean isForSamePart(ThisReference enclosing1, ThisReference enclosing2) {
    TypeElement partClass1 =
        enclosing1 instanceof SuperclassPartEnclosingInstance part1 ? part1.partClass : null;
    TypeElement partClass2 =
        enclosing2 instanceof SuperclassPartEnclosingInstance part2 ? part2.partClass : null;
    return Objects.equals(partClass1, partClass2);
  }

  /**
   * Returns true if {@code farther} denotes an enclosing instance of the object that {@code nearer}
   * denotes, as {@code Outer.this} does for {@code Middle.this} if {@code Middle} is an inner class
   * of {@code Outer}.
   *
   * @param farther a reference to an enclosing instance of {@code this}
   * @param nearer a reference to an enclosing instance of {@code this}
   * @return true if {@code farther} denotes an enclosing instance of {@code nearer}
   */
  private static boolean isEnclosingInstanceOf(ThisReference farther, ThisReference nearer) {
    TypeElement fartherClass = TypesUtils.getTypeElement(farther.getType());
    TypeElement nearerClass = TypesUtils.getTypeElement(nearer.getType());
    return fartherClass != null
        && nearerClass != null
        && !fartherClass.equals(nearerClass)
        && TypesUtils.hasEnclosingInstanceOfType(nearerClass, fartherClass)
        && isForSamePart(farther, nearer);
  }

  /**
   * Returns true if the given {@link ThisReference} denotes {@code this} in code where {@code this}
   * has type {@code thisType}: its class is the class of {@code this} or a supertype of it, and it
   * does not {@linkplain #isPossiblyEnclosingInstance possibly denote an enclosing instance}.
   *
   * <p>A {@link ThisReference} whose class is neither a supertype of {@code thisType} nor the class
   * of an enclosing instance can come from a {@link SideEffectsOnly} annotation that the code being
   * checked inherits. For example, if {@code Parent} is an inner class of {@code Outer}, and a
   * top-level class {@code Child} extends {@code Parent}, then {@code Outer.this} in an annotation
   * that a method of {@code Child} inherits from {@code Parent} denotes the enclosing instance of
   * the {@code Parent} part of the receiver. That is not {@code this}, and code in {@code Child}
   * cannot name it.
   *
   * @param thisReference a {@link ThisReference}
   * @param thisType the type of {@code this} in the code that contains the {@link ThisReference}
   * @return true if the {@link ThisReference} denotes {@code this}
   */
  private static boolean denotesThis(ThisReference thisReference, TypeMirror thisType) {
    if (thisReference instanceof SuperclassPartEnclosingInstance) {
      return false;
    }
    TypeMirror thisReferenceType = thisReference.getType();
    TypeElement thisReferenceClass = TypesUtils.getTypeElement(thisReferenceType);
    TypeElement thisClass = TypesUtils.getTypeElement(thisType);
    return thisReferenceClass != null
        && thisClass != null
        && isSubclassOrSame(thisClass, thisReferenceClass, new HashSet<>(4))
        && !isPossiblyEnclosingInstance(thisReferenceType, thisType);
  }

  /**
   * Returns true if {@code c} is {@code sup} or a subtype of it.
   *
   * @param c a class or interface
   * @param sup a class or interface
   * @param visited the classes and interfaces that this search has already examined; this method
   *     adds {@code c} to it
   * @return true if {@code c} is {@code sup} or a subtype of it, or false if {@code c} is in {@code
   *     visited}
   */
  private static boolean isSubclassOrSame(
      TypeElement c, TypeElement sup, Set<TypeElement> visited) {
    if (c.equals(sup)) {
      return true;
    }
    if (!visited.add(c)) {
      return false;
    }
    List<TypeMirror> supertypes = new ArrayList<>(c.getInterfaces().size() + 1);
    supertypes.add(c.getSuperclass());
    supertypes.addAll(c.getInterfaces());
    for (TypeMirror supertype : supertypes) {
      if (supertype instanceof DeclaredType declaredSupertype
          && isSubclassOrSame((TypeElement) declaredSupertype.asElement(), sup, visited)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given tree is an access to an instance field, other than a qualified {@code
   * this} or {@code super}, as {@code p.f} is. {@link #expressionFromTree} represents such an
   * access as a {@link FieldAccess}.
   *
   * @param memberSelect a member select tree
   * @return true if {@code memberSelect} is an access to an instance field
   */
  private static boolean isInstanceFieldAccess(MemberSelectTree memberSelect) {
    Element field = TreeUtils.elementFromUse(memberSelect);
    // javac represents a qualified `this` or `super`, as in `Outer.this`, as a field named `this`
    // or `super`.
    return field.getKind() == ElementKind.FIELD
        && !ElementUtils.isStatic(field)
        && !TreeUtils.isExplicitThisDereference(memberSelect)
        && !memberSelect.getIdentifier().contentEquals("super");
  }

  /**
   * Returns the given expression, rewritten so that two expressions that denote the same location
   * or value are syntactically equal. The rewriting makes two changes:
   *
   * <ul>
   *   <li>The receiver of every access to a static field becomes the class that declares the field;
   *       see {@link JavaExpression#qualifyStaticFieldsByDeclaringClass}. After this rewriting,
   *       {@code p.global} is no longer reached through {@code p}.
   *   <li>The method of every call that dispatches virtually becomes the method that {@link
   *       #dispatchRepresentative} returns for the call's receiver. A callee's {@link
   *       SideEffectsOnly} annotation names the methods of the callee's class, and the caller's
   *       annotation names the methods of the caller's class, which might override them. For
   *       example, in a class {@code C} that implements an interface {@code I} and overrides its
   *       method {@code box()}, the result for {@code this.box()} names {@code C.box}, whether
   *       {@code this.box()} is written in {@code I}, where it names {@code I.box}, or in {@code
   *       C}.
   * </ul>
   *
   * <p>A call whose receiver is {@code super} does not dispatch virtually, so the result retains
   * the method of such a call. The result also retains a method if the method that represents it is
   * not equally side-effect-free: {@link JavaExpression#containsAsReceiver} treats the result of a
   * call to a side-effect-free method as reached through its receiver, and the rewriting must not
   * change that.
   *
   * @param expr an expression
   * @param thisType the type of the object that {@code this} denotes in {@code expr}. It can be a
   *     subtype of the type that a {@link ThisReference} in {@code expr} records, as when {@code
   *     expr} is written in a supertype or when {@code this} replaced {@code super}. This method
   *     does not use {@code thisType} for a {@link ThisReference} that might denote an enclosing
   *     instance, as {@code Outer.this} does.
   * @param atypeFactory the type factory, used to determine whether a method is side-effect-free
   * @param representatives a cache that maps a method and the class of a call's receiver to the
   *     method's representative; this method reads and updates it
   * @return the expression, with every static field access written in terms of its declaring class
   *     and with the method of every virtual call replaced by its representative
   */
  protected static JavaExpression canonicalize(
      JavaExpression expr,
      TypeMirror thisType,
      AnnotatedTypeFactory atypeFactory,
      Map<IPair<ExecutableElement, TypeElement>, ExecutableElement> representatives) {
    Types types = atypeFactory.getProcessingEnv().getTypeUtils();
    JavaExpression result = JavaExpression.qualifyStaticFieldsByDeclaringClass(expr, types);
    if (!result.containsOfClass(MethodCall.class)) {
      return result;
    }
    JavaExpressionConverter converter =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitMethodCall(MethodCall methodCallExpr, Void unused) {
            MethodCall converted = (MethodCall) super.visitMethodCall(methodCallExpr, unused);
            JavaExpression receiver = converted.getReceiver();
            if (receiver instanceof SuperReference) {
              return converted;
            }
            TypeMirror receiverType = receiver.getType();
            if (receiver instanceof ThisReference
                && !(receiver instanceof SuperclassPartEnclosingInstance)
                && types.isSubtype(types.erasure(thisType), types.erasure(receiverType))
                && !isPossiblyEnclosingInstance(receiverType, thisType)) {
              receiverType = thisType;
            }
            TypeElement receiverClass = TypesUtils.getTypeElement(types.erasure(receiverType));
            if (receiverClass == null) {
              return converted;
            }
            ExecutableElement method = converted.getElement();
            ExecutableElement representative =
                representatives.computeIfAbsent(
                    IPair.of(method, receiverClass),
                    key -> dispatchRepresentative(method, receiverClass, atypeFactory));
            if (representative.equals(method)
                || isSideEffectFree(atypeFactory, representative)
                    != isSideEffectFree(atypeFactory, method)) {
              return converted;
            }
            return new MethodCall(
                converted.getType(), representative, receiver, converted.getArguments());
          }
        };
    return converter.convert(result);
  }

  /**
   * Returns true if a {@link ThisReference} whose type is {@code thisReferenceType} might denote an
   * enclosing instance, as {@code Outer.this} does, in code where {@code this} has type {@code
   * thisType}. For example, if a non-static class {@code Inner} is nested in {@code Outer} and
   * extends it, then within {@code Inner}, {@code Outer.this} is not {@code this}, but the two
   * {@link ThisReference}s are equal and both have a type that is a supertype of {@code Inner}.
   *
   * @param thisReferenceType the type of a {@link ThisReference}
   * @param thisType the type of {@code this} in the code that contains the {@link ThisReference}
   * @return true if the {@link ThisReference} might denote an enclosing instance
   */
  private static boolean isPossiblyEnclosingInstance(
      TypeMirror thisReferenceType, TypeMirror thisType) {
    TypeElement thisReferenceClass = TypesUtils.getTypeElement(thisReferenceType);
    TypeElement thisClass = TypesUtils.getTypeElement(thisType);
    if (thisReferenceClass == null || thisClass == null) {
      return true;
    }
    return !thisReferenceClass.equals(thisClass)
        && TypesUtils.hasEnclosingInstanceOfType(thisClass, thisReferenceClass);
  }

  /**
   * Returns the method that represents {@code method} in a call whose receiver is an instance of
   * {@code receiverClass}.
   *
   * <p>The representative is the method that implements {@code method} in {@code receiverClass}:
   * one that {@code receiverClass} declares or inherits and that overrides {@code method}, or
   * {@code method} itself if no such method overrides it. For example, suppose that {@code C}
   * implements two unrelated interfaces {@code I} and {@code J}, each of which declares {@code
   * box()}. The representative of both {@code I.box} and {@code J.box} is {@code C.box} if {@code
   * C} declares {@code box()}, or the {@code box()} that {@code C} inherits from its superclass.
   *
   * <p>If no method implements {@code method} in {@code receiverClass}, and {@code receiverClass}
   * inherits several abstract methods that have the same signature as {@code method}, then every
   * implementation in a subclass overrides all of them. The representative is the one whose
   * declaring type has the lexicographically least binary name, such as {@code "pkg.Outer$1Local"}
   * for a local interface {@code Local}. Distinct types have distinct binary names, so exactly one
   * declaring type has the least binary name, and the result does not depend on the order in which
   * javac reports the supertypes.
   *
   * <p>The result is {@code method} itself if {@code method} is static or private, if {@code
   * receiverClass} is not a subtype of the class that declares {@code method}, or if several
   * methods that have the same signature as {@code method} are implementations in {@code
   * receiverClass}, none of which overrides the others.
   *
   * @param method a method that a call invokes
   * @param receiverClass the class of the call's receiver
   * @param atypeFactory the type factory
   * @return the method that represents {@code method} in a call whose receiver is an instance of
   *     {@code receiverClass}
   */
  private static ExecutableElement dispatchRepresentative(
      ExecutableElement method, TypeElement receiverClass, AnnotatedTypeFactory atypeFactory) {
    if (ElementUtils.isStatic(method) || method.getModifiers().contains(Modifier.PRIVATE)) {
      return method;
    }
    TypeElement declaringClass = ElementUtils.enclosingTypeElement(method);
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    Types types = env.getTypeUtils();
    Elements elements = env.getElementUtils();
    DeclaredType receiverClassType = (DeclaredType) receiverClass.asType();
    if (declaringClass == null
        || !types.isSubtype(
            types.erasure(receiverClassType), types.erasure(declaringClass.asType()))) {
      return method;
    }
    ExecutableType methodType = (ExecutableType) types.asMemberOf(receiverClassType, method);

    // The methods that `receiverClass` declares or inherits and that have the same signature as
    // `method`, as members of `receiverClass`.
    List<ExecutableElement> sameSignature = new ArrayList<>();
    List<TypeElement> classes =
        new ArrayList<>(ElementUtils.getSuperTypes(receiverClass, elements));
    classes.add(receiverClass);
    for (TypeElement c : classes) {
      for (ExecutableElement m : ElementFilter.methodsIn(c.getEnclosedElements())) {
        if (m.getSimpleName() != method.getSimpleName()
            || ElementUtils.isStatic(m)
            || m.getModifiers().contains(Modifier.PRIVATE)) {
          continue;
        }
        ExecutableType mType = (ExecutableType) types.asMemberOf(receiverClassType, m);
        if (types.isSubsignature(mType, methodType) || types.isSubsignature(methodType, mType)) {
          sameSignature.add(m);
        }
      }
    }

    // The methods in `sameSignature` that no other method in `sameSignature` overrides.
    List<ExecutableElement> notOverridden = new ArrayList<>();
    for (ExecutableElement m : sameSignature) {
      boolean overridden = false;
      for (ExecutableElement other : sameSignature) {
        if (!other.equals(m) && elements.overrides(other, m, receiverClass)) {
          overridden = true;
          break;
        }
      }
      if (!overridden) {
        notOverridden.add(m);
      }
    }

    if (notOverridden.size() == 1) {
      return notOverridden.get(0);
    }
    ExecutableElement result = method;
    String resultClassName = null;
    for (ExecutableElement m : notOverridden) {
      if (!m.getModifiers().contains(Modifier.ABSTRACT)) {
        // Several implementations, none of which overrides the others.  The call might run
        // either one.
        return method;
      }
      TypeElement mClass = ElementUtils.enclosingTypeElement(m);
      if (mClass == null) {
        return method;
      }
      String mClassName = ElementUtils.getBinaryName(mClass);
      if (resultClassName == null || mClassName.compareTo(resultClassName) < 0) {
        result = m;
        resultClassName = mClassName;
      }
    }
    return result;
  }

  /**
   * Returns true if {@code method} is side-effect-free, as {@link MethodCall#containsAsReceiver}
   * determines it.
   *
   * @param atypeFactory the type factory
   * @param method a method
   * @return true if {@code method} is side-effect-free
   */
  private static boolean isSideEffectFree(
      AnnotatedTypeFactory atypeFactory, ExecutableElement method) {
    return PurityUtils.isSideEffectFree(atypeFactory, method)
        || atypeFactory.isSideEffectFree(method);
  }

  @Override
  public Void visitLambdaExpression(LambdaExpressionTree node, Void aVoid) {
    // The body of a lambda runs when the lambda is invoked, which is not necessarily within the
    // method being checked.  Wherever it is invoked, the invocation is a call to a method of a
    // functional interface, and `visitMethodInvocation` checks that call.  The body itself is
    // checked against that interface method's annotation, by
    // `BaseTypeVisitor.checkLambdaSideEffectsOnly`.
    return null;
  }

  @Override
  public Void visitClass(ClassTree node, Void aVoid) {
    // Likewise for the methods of an anonymous, local, or nested class that is declared within
    // the method being checked.  Their bodies run when those methods are called, and each such
    // call is checked where it appears.  (Instance initializers run when the class is
    // instantiated, and `visitNewClass` checks that.)
    return null;
  }

  @Override
  public Void visitAnnotation(AnnotationTree node, Void aVoid) {
    // An annotation is not code that runs, so it has no side effect.  Its arguments must not be
    // scanned: an argument such as the `value = 1` of `@A(value = 1)` is an AssignmentTree whose
    // left-hand side stands for an annotation element rather than for a variable.
    return null;
  }

  /**
   * Returns true if the given field, method, or member class is a member of the given class: the
   * class declares it or inherits it (JLS 8.2). A private member is not inherited. A
   * package-private member is inherited only through a chain of supertypes each of which is in the
   * member's package: if {@code p.A} declares a package-private member, {@code q.B} extends {@code
   * p.A}, and {@code p.C} extends {@code q.B}, then neither {@code q.B} nor {@code p.C} inherits
   * it.
   *
   * <p>This does not consider hiding or overriding: the caller passes the member to which a use
   * resolves.
   *
   * @param member a field, method, or member class
   * @param c a class or interface
   * @return true if {@code member} is a member of {@code c}
   */
  private static boolean isMemberOf(Element member, TypeElement c) {
    if (!(member.getEnclosingElement() instanceof TypeElement declaringClass)) {
      return false;
    }
    return isMemberOf(member, declaringClass, c, new HashSet<>(4));
  }

  /**
   * Returns true if the given member of {@code declaringClass} is a member of {@code c}. See {@link
   * #isMemberOf(Element, TypeElement)}.
   *
   * @param member a field, method, or member class
   * @param declaringClass the class or interface that declares {@code member}
   * @param c a class or interface
   * @param visited the classes and interfaces that this lookup has already examined, such as an
   *     interface that two supertypes of {@code c} both extend. This method adds {@code c} to it.
   * @return true if {@code member} is a member of {@code c}, or false if {@code c} is in {@code
   *     visited}
   */
  private static boolean isMemberOf(
      Element member, TypeElement declaringClass, TypeElement c, Set<TypeElement> visited) {
    if (c.equals(declaringClass)) {
      return true;
    }
    if (!visited.add(c)) {
      // The result for `c` does not depend on the path by which the lookup reached it, so the
      // earlier examination of `c` already determined it.
      return false;
    }
    Set<Modifier> modifiers = member.getModifiers();
    if (modifiers.contains(Modifier.PRIVATE)) {
      return false;
    }
    // A member of an interface that is not private is public.
    boolean packagePrivate =
        !modifiers.contains(Modifier.PUBLIC)
            && !modifiers.contains(Modifier.PROTECTED)
            && !declaringClass.getKind().isInterface();
    if (packagePrivate
        && !ElementUtils.enclosingPackage(c)
            .equals(ElementUtils.enclosingPackage(declaringClass))) {
      return false;
    }
    // `c` inherits the member if one of its direct supertypes has it as a member.
    List<TypeMirror> supertypes = new ArrayList<>(c.getInterfaces().size() + 1);
    supertypes.add(c.getSuperclass());
    supertypes.addAll(c.getInterfaces());
    for (TypeMirror supertype : supertypes) {
      if (supertype instanceof DeclaredType declaredSupertype
          && isMemberOf(
              member, declaringClass, (TypeElement) declaredSupertype.asElement(), visited)) {
        return true;
      }
    }
    return false;
  }

  @Override
  public Void visitAssignment(AssignmentTree node, Void aVoid) {
    JavaExpression lhs = expressionFromTree(node.getVariable(), thisType);
    if (isDisallowedAssignmentTarget(lhs)) {
      disallowedSideEffects.add(IPair.of(node, lhs));
    }
    return super.visitAssignment(node, aVoid);
  }

  @Override
  public Void visitUnary(UnaryTree node, Void aVoid) {
    switch (node.getKind()) {
      case POSTFIX_INCREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, PREFIX_DECREMENT -> {
        JavaExpression operand = expressionFromTree(node.getExpression(), thisType);
        if (isDisallowedAssignmentTarget(operand)) {
          disallowedSideEffects.add(IPair.of(node, operand));
        }
      }
      default -> {}
    }
    return super.visitUnary(node, aVoid);
  }

  @Override
  public Void visitCompoundAssignment(CompoundAssignmentTree node, Void aVoid) {
    JavaExpression lhs = expressionFromTree(node.getVariable(), thisType);
    if (isDisallowedAssignmentTarget(lhs)) {
      disallowedSideEffects.add(IPair.of(node, lhs));
    }
    return super.visitCompoundAssignment(node, aVoid);
  }

  /**
   * Returns the local variables that always hold {@code null} or an object that the given code
   * created: those that are assigned only {@linkplain #isNewOrNull {@code new} expressions or
   * {@code null}}.
   *
   * <p>A local variable that holds an array is not in the result if the code assigns any other
   * non-primitive value to an element of the array, as in {@code a[0] = p}. A callee that modifies
   * the array might also modify the object that the element holds, which might have existed before
   * the call.
   *
   * <p>Only a {@code new} expression is guaranteed to yield an object that did not exist before the
   * method being checked was called. Any other value might be an object that the caller can also
   * reach; for example, a string literal is interned, so {@code String s = "hello";} does not make
   * {@code s} fresh. (That is of no consequence for a String, which cannot be modified.)
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @return the local variables that always hold {@code null} or an object that the code being
   *     checked created
   */
  private static Set<VariableElement> freshLocals(LocalAssignmentScanner localAssignments) {
    Set<VariableElement> result = new HashSet<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.assignedValues.entrySet()) {
      VariableElement local = entry.getKey();
      if (localAssignments.otherwiseAssigned.contains(local)) {
        continue;
      }
      boolean allNewOrNull = true;
      for (ExpressionTree value : entry.getValue()) {
        if (!isNewOrNull(value)) {
          allNewOrNull = false;
          break;
        }
      }
      for (ExpressionTree value :
          localAssignments.elementAssignedValues.getOrDefault(local, Collections.emptyList())) {
        if (!isNewOrNull(value)) {
          allNewOrNull = false;
          break;
        }
      }
      if (allNewOrNull) {
        result.add(local);
      }
    }
    return result;
  }

  /**
   * Returns the {@code new} expressions for objects whose values each of the given local variables
   * might hold, according to the assignments to it.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param freshLocals the local variables that always hold {@code null} or an object that the code
   *     being checked created; see {@link #freshLocals(LocalAssignmentScanner)}
   * @return the {@code new} expressions for objects whose values each of {@code freshLocals} might
   *     hold
   */
  private static Map<VariableElement, List<NewClassTree>> freshLocalCreations(
      LocalAssignmentScanner localAssignments, Set<VariableElement> freshLocals) {
    Map<VariableElement, List<NewClassTree>> result = new HashMap<>(freshLocals.size());
    for (VariableElement local : freshLocals) {
      List<NewClassTree> creations = new ArrayList<>(1);
      for (ExpressionTree value :
          localAssignments.assignedValues.getOrDefault(local, Collections.emptyList())) {
        addNewClassTrees(value, creations);
      }
      result.put(local, creations);
    }
    return result;
  }

  /**
   * Adds to {@code creations} the {@code new} expressions for objects that the given expression
   * might evaluate to, where the expression is one for which {@link #isNewOrNull} returns true.
   *
   * @param tree an expression tree
   * @param creations the list to which to add the {@code new} expressions
   */
  private static void addNewClassTrees(ExpressionTree tree, List<NewClassTree> creations) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (t instanceof NewClassTree newClass) {
      creations.add(newClass);
    } else if (t instanceof ConditionalExpressionTree conditional) {
      addNewClassTrees(conditional.getTrueExpression(), creations);
      addNewClassTrees(conditional.getFalseExpression(), creations);
    }
  }

  /**
   * Returns true if the given expression evaluates to {@code null} or to an object that the
   * expression itself creates. That is, the expression is a {@code new} expression or the {@code
   * null} literal, possibly within parentheses and reference casts, or it is a conditional
   * expression each of whose branches is such an expression. An example is {@code (b ? new Node() :
   * null)}.
   *
   * <p>This method does not look through a cast that involves a primitive type. For example, {@code
   * (int) new Integer(5)} unboxes the new object, and boxing the result might yield a cached {@code
   * Integer} that existed before the call. Likewise, this method does not look through a
   * conditional expression of primitive type.
   *
   * @param tree an expression tree
   * @return true if the given expression evaluates to {@code null} or to an object that it creates
   */
  private static boolean isNewOrNull(ExpressionTree tree) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    return switch (t.getKind()) {
      case NEW_CLASS, NEW_ARRAY, NULL_LITERAL -> true;
      case CONDITIONAL_EXPRESSION -> {
        ConditionalExpressionTree conditional = (ConditionalExpressionTree) t;
        // A conditional expression of primitive type, such as `b ? new Integer(1) : new Long(2)`,
        // unboxes its operands; boxing its result might yield a cached object.
        yield !TreeUtils.typeOf(conditional).getKind().isPrimitive()
            && isNewOrNull(conditional.getTrueExpression())
            && isNewOrNull(conditional.getFalseExpression());
      }
      default -> false;
    };
  }

  /**
   * Collects the values that are assigned to each local variable, and those that are stored in
   * fields, formal parameters, and arrays.
   *
   * <p>This scanner descends into the body of a lambda and of a local or anonymous class, which
   * {@link DisallowedSideEffects} itself does not scan. For an assignment to a local variable, that
   * is harmless. Such a body can assign to a local variable only if the body itself declares that
   * variable: Java permits the body to use a local variable of an enclosing method only if that
   * variable is effectively final, and assigning to a variable makes it not effectively final.
   * Therefore, the extra local variables that this scanner finds in such a body are ones that the
   * code being checked cannot refer to, and no assignment to a local variable of the code being
   * checked goes unseen.
   *
   * <p>By contrast, such a body can store a value in a field or an array that the code being
   * checked also uses. This scanner records that store in {@link #storedValues}, because the body
   * might run before a call that the store affects. This is conservative: in {@code Runnable r = ()
   * -> p.self = this; p.self.bumpOuter();}, the call to {@code bumpOuter()} is treated as if {@code
   * p.self} might be {@code this}, even though the lambda never runs.
   */
  private static class LocalAssignmentScanner extends TreeScanner<Void, Void> {

    /**
     * The values assigned to each local variable, by a declaration's initializer or by an
     * assignment. A local variable that is never so assigned is absent.
     */
    final Map<VariableElement, List<ExpressionTree>> assignedValues = new HashMap<>(2);

    /**
     * The non-primitive values assigned to the elements of the array that each local variable
     * holds, as in {@code a[0] = v}. A local variable with no such assignment is absent.
     */
    final Map<VariableElement, List<ExpressionTree>> elementAssignedValues = new HashMap<>(2);

    /**
     * The local variables that are assigned a value that is not recorded in {@link
     * #assignedValues}: the target of a compound assignment, and the variable of an enhanced {@code
     * for} loop, which each iteration assigns.
     */
    final Set<VariableElement> otherwiseAssigned = new HashSet<>(2);

    /**
     * Maps the variable of each enhanced {@code for} loop to the array or {@code Iterable} that the
     * loop iterates over. Each key is also in {@link #otherwiseAssigned}.
     */
    final Map<VariableElement, ExpressionTree> iteratedExpressions = new HashMap<>(2);

    /**
     * The non-primitive values that are stored other than in a local variable. Each key is a field
     * or formal parameter to which the values are assigned, as in {@code self = v} and {@code x.f =
     * v}, or is a field, formal parameter, or local variable that holds an array to whose elements
     * (or nested elements) the values are assigned, as in {@code a[0] = v} and {@code x.f[0][1] =
     * v}. The receiver of a field is disregarded.
     */
    final Map<VariableElement, List<ExpressionTree>> storedValues = new HashMap<>(2);

    /**
     * The subset of {@link #storedElementValues} that are assigned to nested elements, as in {@code
     * a[0][1] = v}. Such an assignment changes the contents of an array that is an element of the
     * variable's array, and that another variable might hold.
     */
    final Map<VariableElement, List<ExpressionTree>> storedNestedElementValues = new HashMap<>(2);

    /**
     * The subset of {@link #storedValues} that are assigned to the elements (or nested elements) of
     * an array, as in {@code a[0] = v} and {@code x.f[0][1] = v}. This omits a value that is
     * assigned to the variable itself, as in {@code x.f = v}. Such an assignment changes which
     * array the variable holds, but does not change the contents of any array.
     */
    final Map<VariableElement, List<ExpressionTree>> storedElementValues = new HashMap<>(2);

    /** Creates a LocalAssignmentScanner. */
    LocalAssignmentScanner() {}

    /**
     * Returns the type of the implicit receiver of the given non-static member when it is used
     * without a qualifier, or null if it cannot be determined. The receiver is the innermost
     * lexically enclosing instance of whose class the member is a member, whether declared there or
     * inherited (JLS 15.9.2, 15.12.1). The result is {@code thisType} if that class is the class of
     * {@code this}, and otherwise the type of the enclosing class, as for {@code Outer.this}.
     *
     * <p>For example, if a non-static class {@code Inner} is nested in {@code Outer} and extends
     * it, then the receiver of an unqualified call {@code bump()} to a method that {@code Inner}
     * inherits from {@code Outer} is {@code this}, not {@code Outer.this}.
     *
     * @param member a non-static field, method, or member class
     * @param thisType the type of {@code this} in the code that uses {@code member}
     * @return the type of the implicit receiver, or null if it cannot be determined
     */
    static @Nullable TypeMirror implicitReceiverType(Element member, TypeMirror thisType) {
      if (!(member.getEnclosingElement() instanceof TypeElement)) {
        return null;
      }
      TypeElement thisClass = TypesUtils.getTypeElement(thisType);
      for (TypeElement c = thisClass; c != null; c = immediatelyEnclosingInstanceClass(c)) {
        if (isMemberOf(member, c)) {
          return Objects.equals(c, thisClass) ? thisType : c.asType();
        }
      }
      return null;
    }

    /**
     * Returns the class of the immediately enclosing instance of an instance of the given class, or
     * null if it has none. That is the innermost class that lexically encloses {@code c}, if no
     * declaration between them, including {@code c} itself, is static.
     *
     * <p>For a local or anonymous class, the lookup passes through the method, constructor, or
     * initializer that declares it. For example, if {@code Local} is declared in an instance method
     * of {@code Outer}, the result for {@code Local} is {@code Outer}; if the method is static, the
     * result is null.
     *
     * @param c a class or interface
     * @return the class of the immediately enclosing instance of an instance of {@code c}, or null
     */
    static @Nullable TypeElement immediatelyEnclosingInstanceClass(TypeElement c) {
      for (Element e = c; !ElementUtils.isStatic(e); ) {
        e = e.getEnclosingElement();
        if (e == null || e.getKind() == ElementKind.PACKAGE) {
          return null;
        }
        if (e instanceof TypeElement enclosingClass) {
          return enclosingClass;
        }
      }
      return null;
    }

    @Override
    public Void visitAnnotation(AnnotationTree node, Void aVoid) {
      // An annotation assigns nothing; see `DisallowedSideEffects.visitAnnotation`.
      return null;
    }

    @Override
    public Void visitVariable(VariableTree node, Void aVoid) {
      ExpressionTree initializer = node.getInitializer();
      if (initializer != null) {
        // A declaration with no initializer says nothing about what the variable holds.
        VariableElement variable = TreeUtils.elementFromDeclaration(node);
        record(variable, initializer);
        if (variable.getKind() == ElementKind.FIELD && !variable.asType().getKind().isPrimitive()) {
          storedValues.computeIfAbsent(variable, k -> new ArrayList<>(1)).add(initializer);
        }
      }
      return super.visitVariable(node, aVoid);
    }

    @Override
    public Void visitEnhancedForLoop(EnhancedForLoopTree node, Void aVoid) {
      // Each iteration assigns the loop variable an element of the iterable or array, which might
      // be an object that existed before the method was called.  That assignment does not appear
      // in the source code, so neither `visitVariable` nor `visitAssignment` adds it to
      // `assignedValues`.  Adding the variable to `otherwiseAssigned` prevents the variable from
      // being treated as fresh or as in `sideEffectsOnlyLocals`.  For example, in
      // `for (Object o : list) { o = new Object(); ... }`, `o` is not fresh, even though the only
      // assignment in the source code assigns a `new` expression.
      VariableElement local = localVariable(TreeUtils.elementFromDeclaration(node.getVariable()));
      if (local != null) {
        otherwiseAssigned.add(local);
        iteratedExpressions.put(local, node.getExpression());
      }
      return super.visitEnhancedForLoop(node, aVoid);
    }

    @Override
    public Void visitAssignment(AssignmentTree node, Void aVoid) {
      ExpressionTree target = node.getVariable();
      ExpressionTree value = node.getExpression();
      Element assigned = assignedVariable(target);
      record(assigned, value);
      // A primitive value is not an object, so storing it in an array does not make an existing
      // object reachable from the array.
      if (assigned == null && !TreeUtils.typeOf(target).getKind().isPrimitive()) {
        // For an array access such as `a[0]`, `elementFromTree` returns the element for `a`.
        VariableElement array = localVariable(TreeUtils.elementFromTree(target));
        if (array != null) {
          elementAssignedValues.computeIfAbsent(array, k -> new ArrayList<>(1)).add(value);
        }
      }
      recordStore(target, value);
      return super.visitAssignment(node, aVoid);
    }

    /**
     * Records one assignment in {@link #storedValues}, and in {@link #storedElementValues} if the
     * target is an array element. Does nothing if the target is a local variable, is of primitive
     * type, or is an element of an array that is not held by a variable.
     *
     * @param target the left-hand side of an assignment
     * @param value the assigned value
     */
    private void recordStore(ExpressionTree target, ExpressionTree value) {
      if (TreeUtils.typeOf(target).getKind().isPrimitive()) {
        return;
      }
      ExpressionTree stored = TreeUtils.withoutParensOrReferenceCasts(target);
      boolean isElement = false;
      boolean isNestedElement = false;
      while (stored instanceof ArrayAccessTree arrayAccess) {
        stored = TreeUtils.withoutParensOrReferenceCasts(arrayAccess.getExpression());
        isNestedElement = isElement;
        isElement = true;
      }
      if ((stored instanceof IdentifierTree || stored instanceof MemberSelectTree)
          && TreeUtils.elementFromTree(stored) instanceof VariableElement variable
          && (isElement || localVariable(variable) == null)) {
        storedValues.computeIfAbsent(variable, k -> new ArrayList<>(1)).add(value);
        if (isElement) {
          storedElementValues.computeIfAbsent(variable, k -> new ArrayList<>(1)).add(value);
        }
        if (isNestedElement) {
          // The target is an element of an array that is itself an array element.
          storedNestedElementValues.computeIfAbsent(variable, k -> new ArrayList<>(1)).add(value);
        }
      }
    }

    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree node, Void aVoid) {
      // The only compound assignment that applies to a reference type is `+=` on a String.  Its
      // result is a fresh String, but a String cannot be modified, so nothing is gained by
      // treating the variable as fresh or as in `sideEffectsOnlyLocals`.
      VariableElement local = localVariable(assignedVariable(node.getVariable()));
      if (local != null) {
        otherwiseAssigned.add(local);
      }
      return super.visitCompoundAssignment(node, aVoid);
    }

    /**
     * Returns the variable that an assignment to the given target changes, if the target is a
     * variable itself, and null otherwise. For example, this returns null for an array access such
     * as {@code a[0]}: assigning to it changes an element of the array, not the variable {@code a}.
     * ({@link TreeUtils#elementFromTree} would return the element for {@code a}.)
     *
     * @param target the left-hand side of an assignment
     * @return the variable that the assignment changes, or null if it changes no variable
     */
    private static @Nullable Element assignedVariable(ExpressionTree target) {
      ExpressionTree stripped = TreeUtils.withoutParens(target);
      if (stripped instanceof IdentifierTree) {
        return TreeUtils.elementFromTree(stripped);
      }
      return null;
    }

    /**
     * Records one assignment of a value to a variable. Does nothing if the variable is not a local
     * variable.
     *
     * @param element the variable that is assigned to, or null if the assignment target is not a
     *     variable
     * @param value the assigned value
     */
    private void record(@Nullable Element element, ExpressionTree value) {
      VariableElement local = localVariable(element);
      if (local == null) {
        return;
      }
      assignedValues.computeIfAbsent(local, k -> new ArrayList<>(1)).add(value);
    }

    /**
     * Returns the given element if it is a local variable or a try-with-resources resource
     * variable, and null otherwise.
     *
     * @param element an element, or null
     * @return the element if it is a local variable, otherwise null
     */
    private static @Nullable VariableElement localVariable(@Nullable Element element) {
      if (element != null
          && (element.getKind() == ElementKind.LOCAL_VARIABLE
              || element.getKind() == ElementKind.RESOURCE_VARIABLE)) {
        return (VariableElement) element;
      }
      return null;
    }
  }
}
