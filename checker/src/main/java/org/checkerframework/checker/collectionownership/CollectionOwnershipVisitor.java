package org.checkerframework.checker.collectionownership;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import java.util.List;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.collectionownership.qual.CreatesCollectionObligation;
import org.checkerframework.checker.mustcall.qual.CreatesMustCallFor;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.resourceleak.MustCallConsistencyAnalyzer;
import org.checkerframework.checker.resourceleak.ResourceLeakUtils;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.common.basetype.OverrideChecker;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * The visitor for the Collection Ownership Checker. This visitor is similar to BaseTypeVisitor, but
 * overrides methods that don't work well with the ownership type hierarchy because it doesn't use
 * the top type as the default type.
 */
public class CollectionOwnershipVisitor
    extends BaseTypeVisitor<CollectionOwnershipAnnotatedTypeFactory> {

  /**
   * Creates a new CollectionOwnershipVisitor.
   *
   * @param checker the type-checker associated with this visitor
   */
  public CollectionOwnershipVisitor(BaseTypeChecker checker) {
    super(checker);
  }

  @Override
  public Void visitAnnotation(AnnotationTree tree, Void p) {
    AnnotationMirror am = TreeUtils.annotationFromAnnotationTree(tree);
    if (AnnotationUtils.areSame(am, atypeFactory.BOTTOM)
        || (AnnotationUtils.areSame(am, atypeFactory.OWNINGCOLLECTIONWITHOUTOBLIGATION)
            && !isOnParameterOrReceiver(getCurrentPath()))) {
      checker.reportError(tree, "illegal.type.annotation", tree);
    }
    return super.visitAnnotation(tree, p);
  }

  /**
   * Returns true if the given annotation is on a method's parameter or receiver: in its modifiers,
   * as in {@code @A List<Resource> rs}, or on the top-level type, as in {@code java.util.@A
   * List<Resource> rs}. An annotation on a type argument, as in {@code List<@A Resource> rs}, is
   * not on the parameter.
   *
   * @param annotationPath the path to an annotation
   * @return true if the annotation is on a method's parameter or receiver
   */
  private boolean isOnParameterOrReceiver(TreePath annotationPath) {
    // Walk up from the annotation to the variable, through the modifiers or through the type
    // trees that annotate the top-level type.
    Tree child = annotationPath.getLeaf();
    TreePath variablePath = annotationPath.getParentPath();
    while (variablePath != null
        && (variablePath.getLeaf() instanceof ModifiersTree
            || variablePath.getLeaf() instanceof AnnotatedTypeTree
            || (variablePath.getLeaf() instanceof ParameterizedTypeTree parameterized
                && parameterized.getType().equals(child)))) {
      child = variablePath.getLeaf();
      variablePath = variablePath.getParentPath();
    }
    if (variablePath == null
        || !(variablePath.getLeaf() instanceof VariableTree variable)
        || !(variablePath.getParentPath().getLeaf() instanceof MethodTree method)) {
      return false;
    }
    return method.getParameters().contains(variable)
        || variable.equals(method.getReceiverParameter());
  }

  @Override
  public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
    // Enforce source-level mutator restrictions before base type-checking.
    checkCreatesCollectionObligationInvocation(tree);
    checkCreatesMustCallForTargetsNotReassigned(tree);
    return super.visitMethodInvocation(tree, p);
  }

  /**
   * Reports {@code collection.mutator.receiver.reassigned} at each receiver or argument of {@code
   * tree} that is a resource collection and a {@code @CreatesMustCallFor} target of the invocation,
   * if an argument evaluated after it reassigns the variable that it reads. For example, the
   * checker reports {@code xs} in {@code refill(xs, (xs = new ArrayList<>()).size())}, where {@code
   * refill} is annotated {@code @CreatesMustCallFor("#1")}. The callee might insert into the
   * collection that {@code xs} referred to before the reassignment, but after the invocation {@code
   * xs} refers to a different collection, so the checker cannot track the collection that the
   * callee received.
   *
   * @param tree a method invocation
   */
  private void checkCreatesMustCallForTargetsNotReassigned(MethodInvocationTree tree) {
    ExecutableElement methodElement = TreeUtils.elementFromUse(tree);
    RLCCalledMethodsAnnotatedTypeFactory rlAtf =
        ResourceLeakUtils.getRLCCalledMethodsAnnotatedTypeFactory(atypeFactory);
    if (rlAtf.getDeclAnnotation(methodElement, CreatesMustCallFor.class) == null
        && rlAtf.getDeclAnnotation(methodElement, CreatesMustCallFor.List.class) == null) {
      return;
    }
    MethodInvocationNode node =
        atypeFactory.getFirstNodeOfKindForTree(tree, MethodInvocationNode.class);
    if (node == null) {
      return;
    }
    List<JavaExpression> targets = atypeFactory.getCreatesMustCallForTargets(node);
    ExpressionTree receiverTree = TreeUtils.getReceiverTree(tree);
    if (receiverTree != null
        && isResourceCollectionTarget(receiverTree, targets)
        && ResourceLeakUtils.isReceiverReassignedByArgument(tree)) {
      reportTargetReassigned(receiverTree, methodElement);
    }
    List<? extends ExpressionTree> arguments = tree.getArguments();
    for (int i = 0; i < arguments.size(); i++) {
      ExpressionTree argument = arguments.get(i);
      if (isResourceCollectionTarget(argument, targets)
          && ResourceLeakUtils.isReassignedByLaterArgument(tree, i)) {
        reportTargetReassigned(argument, methodElement);
      }
    }
  }

  /**
   * Returns true if {@code expr} is a resource collection and is one of {@code targets}.
   *
   * @param expr a receiver or argument of an invocation
   * @param targets the {@code @CreatesMustCallFor} targets of the invocation
   * @return true if {@code expr} is a resource collection and is one of {@code targets}
   */
  private boolean isResourceCollectionTarget(ExpressionTree expr, List<JavaExpression> targets) {
    return atypeFactory.isResourceCollection(expr)
        && targets.contains(JavaExpression.fromTree(TreeUtils.withoutParensOrCasts(expr)));
  }

  /**
   * Reports {@code collection.mutator.receiver.reassigned} at {@code expr}.
   *
   * @param expr a receiver or argument that a later argument reassigns
   * @param methodElement the invoked method; used for diagnostics
   */
  private void reportTargetReassigned(ExpressionTree expr, ExecutableElement methodElement) {
    checker.reportError(
        expr,
        "collection.mutator.receiver.reassigned",
        methodElement.getSimpleName().toString(),
        expr.toString());
  }

  /**
   * Checks a call to a method annotated {@code @CreatesCollectionObligation}.
   *
   * <p>A {@code @NotOwningCollection} receiver may only accept an inserted argument that is
   * definitely non-owning at the call site. Owning receivers are allowed; RLC models any collection
   * obligation they create.
   *
   * @param tree the method invocation tree
   */
  private void checkCreatesCollectionObligationInvocation(MethodInvocationTree tree) {
    ExecutableElement methodElement = TreeUtils.elementFromUse(tree);
    if (!atypeFactory.isCreatesCollectionObligationMethod(methodElement)) {
      return;
    }
    if (ElementUtils.isStatic(methodElement) || tree.getArguments().isEmpty()) {
      return;
    }
    ExpressionTree receiverTree = TreeUtils.getReceiverTree(tree);
    boolean receiverIsNotOwningCollection;
    if (receiverTree == null) {
      // An implicit receiver, such as in `add(r)` within a subclass of a collection.
      AnnotatedTypeMirror receiverType = atypeFactory.getReceiverType(tree);
      if (receiverType == null
          || !atypeFactory.isResourceCollection(receiverType.getUnderlyingType())) {
        return;
      }
      receiverIsNotOwningCollection =
          atypeFactory.getCoType(receiverType.getPrimaryAnnotations())
              == CollectionOwnershipAnnotatedTypeFactory.CollectionOwnershipType
                  .NotOwningCollection;
    } else {
      if (!atypeFactory.isResourceCollection(receiverTree)) {
        return;
      }
      // Java evaluates the receiver before the arguments, so the store after the receiver
      // determines whether it is @NotOwningCollection, even if an argument reassigns the receiver
      // variable, as in `x.add((x = y).size(), r)`.
      receiverIsNotOwningCollection =
          getCoTypeAtTree(receiverTree, atypeFactory.getStoreAfter(receiverTree))
              == CollectionOwnershipAnnotatedTypeFactory.CollectionOwnershipType
                  .NotOwningCollection;
    }
    // Owning receivers are handled by CO analysis.  That analysis attributes the insertion to the
    // collection that the receiver variable refers to after the arguments are evaluated, so it
    // cannot handle an argument that reassigns the receiver variable, as in
    // `x.add(make((x = y).size()))`.
    if (!receiverIsNotOwningCollection) {
      if (receiverTree != null && ResourceLeakUtils.isReceiverReassignedByArgument(tree)) {
        checker.reportError(
            receiverTree,
            "collection.mutator.receiver.reassigned",
            methodElement.getSimpleName().toString(),
            receiverTree.toString());
      }
      return;
    }
    ExpressionTree insertedArgumentTree = atypeFactory.getInsertedArgumentTree(tree);
    if (insertedArgumentTree == null) {
      return;
    }
    if (atypeFactory.getCollectionMutatorArgumentKind(methodElement, insertedArgumentTree)
        != CollectionOwnershipAnnotatedTypeFactory.CollectionMutatorArgumentKind
            .DEFINITELY_NON_OWNING) {
      checker.reportError(
          insertedArgumentTree,
          "illegal.collection.mutator.owning.insert.into.notowning",
          methodElement.getSimpleName().toString(),
          TreeUtils.toStringTruncated(insertedArgumentTree, 60));
    }
  }

  /**
   * Returns the flow-sensitive collection-ownership qualifier that the given expression has in the
   * given store, or its declared qualifier if the store has no value for it.
   *
   * @param expr an expression tree
   * @param store a store at a program point where {@code expr} is in scope, or null if none is
   *     available
   * @return the collection-ownership qualifier for {@code expr}, or {@code null} if it has none
   */
  private CollectionOwnershipAnnotatedTypeFactory.@Nullable CollectionOwnershipType getCoTypeAtTree(
      ExpressionTree expr, @Nullable CollectionOwnershipStore store) {
    if (store != null) {
      JavaExpression je = JavaExpression.fromTree(expr);
      if (CFAbstractStore.canInsertJavaExpression(je)) {
        CFValue v = store.getValue(je);
        if (v != null) {
          return atypeFactory.getCoType(v.getAnnotations());
        }
      }
    }
    // The store has no value, for example for a field after a method call: use its declared type.
    return atypeFactory.getCoType(atypeFactory.getAnnotatedType(expr).getPrimaryAnnotations());
  }

  /**
   * This method checks that the result type of a constructor is a supertype of the declared type on
   * the class, if one exists.
   *
   * <p>This method typically issues a warning if the result type of the constructor is not top,
   * because in top-default type systems that indicates a potential problem. For the Collection
   * Ownership Checker, this does not apply, since the default return type is bottom. This is
   * justified by examining all return types and setting them to a safe default in {@code
   * CollectionOwnershipTypeAnnotator#visitExecutable}.
   *
   * @param constructorType an AnnotatedExecutableType for the constructor
   * @param constructorElement element that declares the constructor
   */
  @Override
  protected void checkConstructorResult(
      AnnotatedExecutableType constructorType, ExecutableElement constructorElement) {
    TypeElement enclosingType = ElementUtils.enclosingTypeElement(constructorElement);
    if (enclosingType == null) {
      throw new BugInCF(
          "Every constructor has an enclosing type, but this one does not: " + constructorElement);
    }
    AnnotatedTypeMirror defaultType = atypeFactory.getAnnotatedType(enclosingType);
    AnnotationMirror defaultAnno = defaultType.getPrimaryAnnotationInHierarchy(atypeFactory.TOP);
    AnnotatedTypeMirror resultType = constructorType.getReturnType();
    AnnotationMirror resultAnno = resultType.getPrimaryAnnotationInHierarchy(atypeFactory.TOP);
    if (defaultAnno == null || resultAnno == null) {
      return;
    }
    if (!qualHierarchy.isSubtypeShallow(
        defaultAnno, defaultType.getUnderlyingType(), resultAnno, resultType.getUnderlyingType())) {
      checker.reportError(
          constructorElement, "inconsistent.constructor.type", resultAnno, defaultAnno);
    }
  }

  @Override
  protected OverrideChecker createOverrideChecker(
      Tree overriderTree,
      AnnotatedExecutableType overriderMethodType,
      AnnotatedTypeMirror overriderType,
      AnnotatedTypeMirror overriderReturnType,
      AnnotatedExecutableType overriddenMethodType,
      AnnotatedDeclaredType overriddenType,
      AnnotatedTypeMirror overriddenReturnType) {
    return new CollectionOwnershipOverrideChecker(
        overriderTree,
        overriderMethodType,
        overriderType,
        overriderReturnType,
        overriddenMethodType,
        overriddenType,
        overriddenReturnType);
  }

  /**
   * An override checker that does not check the receiver of an overriding method whose receiver
   * type is not a collection (see {@link ResourceLeakUtils#isCollection}), such as a user-defined
   * class that overrides {@code toString()}. No value of such a type is a resource collection, so
   * the collection ownership qualifier of the overridden method's receiver, such as the
   * {@code @NotOwningCollection} receiver of {@link Object#toString()}, does not constrain the
   * overrider.
   */
  private class CollectionOwnershipOverrideChecker extends OverrideChecker {

    /**
     * Creates a CollectionOwnershipOverrideChecker.
     *
     * @param overriderTree the AST node of the overriding method or method reference
     * @param overrider the type of the overriding method
     * @param overriderType the type enclosing the overrider method, usually an
     *     AnnotatedDeclaredType; for method references, it might be something else
     * @param overriderReturnType the return type of the overriding method
     * @param overridden the type of the overridden method
     * @param overriddenType the declared type enclosing the overridden method
     * @param overriddenReturnType the return type of the overridden method
     */
    CollectionOwnershipOverrideChecker(
        Tree overriderTree,
        AnnotatedExecutableType overrider,
        AnnotatedTypeMirror overriderType,
        AnnotatedTypeMirror overriderReturnType,
        AnnotatedExecutableType overridden,
        AnnotatedDeclaredType overriddenType,
        AnnotatedTypeMirror overriddenReturnType) {
      super(
          CollectionOwnershipVisitor.this,
          overriderTree,
          overrider,
          overriderType,
          overriderReturnType,
          overridden,
          overriddenType,
          overriddenReturnType);
    }

    @Override
    protected boolean checkReceiverOverride() {
      AnnotatedDeclaredType overriderReceiver = overrider.getReceiverType();
      if (overriderReceiver != null
          && !ResourceLeakUtils.isCollection(
              overriderReceiver.getUnderlyingType(), atypeFactory.getProcessingEnv())) {
        return true;
      }
      return super.checkReceiverOverride();
    }
  }

  /**
   * Change the default for exception parameter lower bounds to bottom, to prevent false positives.
   *
   * @return a set containing only the Bottom annotation
   */
  @Override
  protected AnnotationMirrorSet getExceptionParameterLowerBoundAnnotations() {
    return new AnnotationMirrorSet(atypeFactory.BOTTOM);
  }

  @Override
  public void processMethodTree(String className, MethodTree tree) {
    ExecutableElement method = TreeUtils.elementFromDeclaration(tree);
    if (method != null
        && atypeFactory.getDeclAnnotation(method, CreatesCollectionObligation.class) != null) {
      checkInsertedParameter(tree, method);
    }
    if (method != null) {
      checkOwningCollectionOverrides(tree, method);
    }
    super.processMethodTree(className, tree);
  }

  /**
   * Checks that an overriding method keeps the collection ownership of the method that it
   * overrides: 1) if the overridden method has an {@code @OwningCollection} parameter, then that
   * parameter is not {@code @NotOwningCollection} in the overrider, and 2) if the overridden method
   * has a {@code @NotOwningCollection} return, then the overrider's return is not
   * {@code @OwningCollection}. The ordinary override check permits both, but a caller that sees
   * only the overridden method would then lose track of the obligations of the collection's
   * elements.
   *
   * @param tree overriding method, for error reporting
   * @param overrider element for overriding method
   */
  private void checkOwningCollectionOverrides(MethodTree tree, ExecutableElement overrider) {
    AnnotatedExecutableType overriderType = atypeFactory.getAnnotatedType(overrider);
    for (ExecutableElement overridden : ElementUtils.getOverriddenMethods(overrider, this.types)) {
      AnnotatedExecutableType overriddenType = atypeFactory.getAnnotatedType(overridden);
      // Check for @OwningCollection parameters.
      for (int i = 0; i < overridden.getParameters().size(); i++) {
        AnnotatedTypeMirror overriddenParam = overriddenType.getParameterTypes().get(i);
        AnnotatedTypeMirror overriderParam = overriderType.getParameterTypes().get(i);
        if (overriddenParam.hasPrimaryAnnotation(atypeFactory.OWNINGCOLLECTION)
            && overriderParam.hasPrimaryAnnotation(atypeFactory.NOTOWNINGCOLLECTION)
            && atypeFactory.isResourceCollection(overriderParam.getUnderlyingType())) {
          checker.reportError(
              tree,
              "owningcollection.override.param",
              overrider.getParameters().get(i).getSimpleName().toString(),
              overrider.getSimpleName().toString(),
              ElementUtils.getEnclosingClassName(overrider),
              overridden.getSimpleName().toString(),
              ElementUtils.getEnclosingClassName(overridden));
        }
      }
      // Check for @NotOwningCollection returns.
      AnnotatedTypeMirror overriddenReturn = overriddenType.getReturnType();
      AnnotatedTypeMirror overriderReturn = overriderType.getReturnType();
      if (overriddenReturn.hasPrimaryAnnotation(atypeFactory.NOTOWNINGCOLLECTION)
          && overriderReturn.hasPrimaryAnnotation(atypeFactory.OWNINGCOLLECTION)
          && atypeFactory.isResourceCollection(overriderReturn.getUnderlyingType())) {
        checker.reportError(
            tree,
            "owningcollection.override.return",
            overrider.getSimpleName().toString(),
            ElementUtils.getEnclosingClassName(overrider),
            overridden.getSimpleName().toString(),
            ElementUtils.getEnclosingClassName(overridden));
      }
    }
  }

  /**
   * Issues an error if a {@code @CreatesCollectionObligation} method is not an instance method of a
   * collection (key "creates.collection.obligation.target"), or if the parameter that it inserts
   * does not have the collection's element type and is not a collection, for a method that inserts
   * all the elements of another collection (keys "creates.collection.obligation.element" and
   * "creates.collection.obligation.element.missing"). See {@link
   * CreatesCollectionObligation#element}.
   *
   * @param tree the declaration of a {@code @CreatesCollectionObligation} method
   * @param method the method's element
   */
  private void checkInsertedParameter(MethodTree tree, ExecutableElement method) {
    TypeElement collectionElt = ElementUtils.enclosingTypeElement(method);
    if (ElementUtils.isStatic(method)
        || collectionElt == null
        || !ResourceLeakUtils.isCollection(
            collectionElt.asType(), atypeFactory.getProcessingEnv())) {
      checker.reportError(tree, "creates.collection.obligation.target", method.getSimpleName());
      return;
    }
    // Check the inserted parameter even if the collection has no element type, as a `Map` has none.
    int index = atypeFactory.getInsertedParameterIndex(method);
    if (index < 0) {
      String reference = atypeFactory.getInsertedParameterReference(method);
      checker.reportError(
          tree,
          "creates.collection.obligation.element.missing",
          method.getSimpleName(),
          reference.isEmpty() ? "its last parameter" : "parameter " + reference);
      return;
    }
    TypeMirror elementType =
        ResourceLeakUtils.getCollectionElementType(
            collectionElt.asType(), atypeFactory.getProcessingEnv());
    if (elementType == null) {
      return;
    }
    VariableElement param = method.getParameters().get(index);
    if (!atypeFactory.insertsSingleElement(method)
        && !ResourceLeakUtils.isCollection(param.asType(), atypeFactory.getProcessingEnv())) {
      checker.reportError(
          tree,
          "creates.collection.obligation.element",
          method.getSimpleName(),
          param.getSimpleName(),
          elementType);
    }
  }

  /**
   * Also checks that the {@code @CollectionFieldDestructor} postcondition of a destructor, that is,
   * a must-call method of its class, holds when the destructor throws an exception. Calling the
   * destructor fulfills the caller's obligation even if the destructor throws, so nothing else
   * disposes of the fields.
   */
  @Override
  protected void checkPostcondition(
      MethodTree methodTree, AnnotationMirror annotation, JavaExpression expression) {
    super.checkPostcondition(methodTree, annotation, expression);
    ExecutableElement method = TreeUtils.elementFromDeclaration(methodTree);
    if (method == null
        || !ResourceLeakUtils.getRLCCalledMethodsAnnotatedTypeFactory(atypeFactory)
            .isMustCallMethod(method)) {
      return;
    }
    CollectionOwnershipStore exitStore = atypeFactory.getExceptionalExitStore(methodTree);
    if (exitStore == null) {
      return;
    }
    CFValue value = exitStore.getValue(expression);
    AnnotationMirror inferredAnno =
        value == null
            ? null
            : qualHierarchy.findAnnotationInSameHierarchy(value.getAnnotations(), annotation);
    if (inferredAnno == null || !checkContract(expression, annotation, inferredAnno, exitStore)) {
      String expressionString = expression.toString();
      checker.reportError(
          methodTree,
          "contracts.exceptional.postcondition",
          methodTree.getName(),
          contractExpressionAndType(expressionString, inferredAnno),
          contractExpressionAndType(expressionString, annotation));
    }
  }

  @Override
  public Void visitVariable(VariableTree tree, Void p) {
    Element elt = TreeUtils.elementFromDeclaration(tree);
    if (elt != null && atypeFactory.isResourceCollectionField(elt)) {
      if (elt.getModifiers().contains(Modifier.STATIC)) {
        // error: static resource collection fields not supported
        checker.reportError(tree, "static.resource.collection.field", tree);
      }
      if (atypeFactory.isOwningCollectionField(elt)) {
        checkOwningCollectionField(tree);
      }
    }
    return super.visitVariable(tree, p);
  }

  /**
   * Checks validity of an {@code OwningCollection} field {@code field}. Say the element type {@code
   * field} is {@code @MustCall("m"}}. This method checks that the enclosing class of {@code field}
   * has a type {@code @MustCall("m2")} for some method {@code m2}, and that {@code m2} has an
   * annotation {@code @CollectionFieldDestructor("field")}, guaranteeing that the {@code @MustCall}
   * obligation of the field will be satisfied.
   *
   * @param fieldTree the declaration of the field to check
   */
  private void checkOwningCollectionField(VariableTree fieldTree) {
    VariableElement fieldElement = TreeUtils.elementFromDeclaration(fieldTree);
    if (fieldElement == null) {
      return;
    }
    List<String> mustCallValues = atypeFactory.getMustCallValuesOfElements(fieldTree);

    if (mustCallValues == null || mustCallValues.isEmpty()) {
      return;
    }

    TypeElement enclosingElement = (TypeElement) fieldElement.getEnclosingElement();
    String error = fieldDestructorError(fieldElement, enclosingElement);
    if (error != null) {
      checker.reportError(
          fieldTree,
          "unfulfilled.field.obligations",
          fieldTree.getName().toString(),
          MustCallConsistencyAnalyzer.formatMissingMustCallMethods(mustCallValues),
          error);
    }
  }

  /**
   * Returns null if some must-call method of the given class destructs the given owning collection
   * field, or else a description of why none does.
   *
   * @param field an owning collection field of {@code classElement}, declared in it or inherited
   * @param classElement a class
   * @return null if {@code field} is destructed by a must-call method of {@code classElement}, or
   *     else an explanation of the failure
   */
  private @Nullable String fieldDestructorError(VariableElement field, TypeElement classElement) {
    RLCCalledMethodsAnnotatedTypeFactory rlAtf =
        ResourceLeakUtils.getRLCCalledMethodsAnnotatedTypeFactory(atypeFactory);
    List<String> classMustCallValues = rlAtf.getMustCallValues(classElement);

    if (classMustCallValues == null) {
      return " The enclosing element "
          + ElementUtils.getQualifiedName(classElement)
          + " has no @MustCall annotation";
    } else if (classMustCallValues.isEmpty()) {
      return " The enclosing element "
          + ElementUtils.getQualifiedName(classElement)
          + " has an empty @MustCall annotation";
    }
    // A @MustCall value is a method name, and a call to any overload with that name satisfies the
    // obligation.  So a must-call method destructs the field only if every overload with its name
    // in the class, declared or inherited, is annotated @CollectionFieldDestructor for the field.
    // getAllMembers omits a method that the class overrides.
    List<? extends Element> members = elements.getAllMembers(classElement);
    // An overload of a must-call method that does not destruct the field, or null if none.
    ExecutableElement nonDestructorOverload = null;
    for (String mustCallMethodName : classMustCallValues) {
      boolean hasOverload = false;
      ExecutableElement failingOverload = null;
      for (Element member : members) {
        if (member.getKind() == ElementKind.METHOD
            && member.getSimpleName().contentEquals(mustCallMethodName)) {
          hasOverload = true;
          if (!atypeFactory.isCollectionFieldDestructorFor((ExecutableElement) member, field)) {
            failingOverload = (ExecutableElement) member;
            break;
          }
        }
      }
      if (hasOverload && failingOverload == null) {
        return null;
      }
      if (nonDestructorOverload == null
          && failingOverload != null
          && hasDestructorOverload(members, mustCallMethodName, field)) {
        nonDestructorOverload = failingOverload;
      }
    }
    String fieldName = field.getSimpleName().toString();
    if (nonDestructorOverload != null) {
      TypeElement declaringClass = ElementUtils.enclosingTypeElement(nonDestructorOverload);
      return " The overload "
          + (declaringClass == null ? "" : declaringClass.getSimpleName() + ".")
          + ElementUtils.getSimpleSignature(nonDestructorOverload)
          + " is not annotated @CollectionFieldDestructor("
          + fieldName
          + ").";
    }
    return " No Destructor Method annotated @CollectionFieldDestructor(" + fieldName + ") found.";
  }

  /**
   * Returns true if one of the given members is a method with the given name that is a
   * {@code @CollectionFieldDestructor} for the given field.
   *
   * @param members the members of a class
   * @param methodName a method name
   * @param field a field
   * @return true if some method named {@code methodName} in {@code members} destructs {@code field}
   */
  private boolean hasDestructorOverload(
      List<? extends Element> members, String methodName, VariableElement field) {
    for (Element member : members) {
      if (member.getKind() == ElementKind.METHOD
          && member.getSimpleName().contentEquals(methodName)
          && atypeFactory.isCollectionFieldDestructorFor((ExecutableElement) member, field)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Also checks that the inherited owning collection fields of the class are still destructed by a
   * must-call method of the class. A subclass can break this by declaring a new overload of the
   * destructor, such as {@code close(int)}: a call to that overload satisfies the class's
   * obligation, but does not dispose of the field's elements. A field is checked only if its
   * destructor check succeeds in the superclass, to avoid reporting the same problem repeatedly.
   */
  @Override
  public void processClassTree(ClassTree classTree) {
    TypeElement classElement = TreeUtils.elementFromDeclaration(classTree);
    TypeElement superclass =
        classElement == null ? null : TypesUtils.getTypeElement(classElement.getSuperclass());
    if (classElement != null && superclass != null) {
      for (VariableElement field : ElementUtils.getAllFieldsIn(classElement, elements)) {
        if (ElementUtils.isStatic(field)
            || field.getEnclosingElement().equals(classElement)
            || !atypeFactory.isOwningCollectionField(field)) {
          continue;
        }
        List<String> mustCallValues = atypeFactory.getMustCallValuesOfElements(field);
        if (mustCallValues == null || mustCallValues.isEmpty()) {
          continue;
        }
        if (fieldDestructorError(field, superclass) != null) {
          continue;
        }
        String error = fieldDestructorError(field, classElement);
        if (error != null) {
          checker.reportError(
              classTree,
              "unfulfilled.field.obligations",
              field.getSimpleName().toString(),
              MustCallConsistencyAnalyzer.formatMissingMustCallMethods(mustCallValues),
              error);
        }
      }
    }
    super.processClassTree(classTree);
  }
}
