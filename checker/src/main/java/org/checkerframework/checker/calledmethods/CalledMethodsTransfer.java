package org.checkerframework.checker.calledmethods;

import com.sun.source.tree.Tree;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethodsVarargs;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.resourceleak.ResourceLeakChecker;
import org.checkerframework.common.accumulation.AccumulationStore;
import org.checkerframework.common.accumulation.AccumulationTransfer;
import org.checkerframework.common.accumulation.AccumulationValue;
import org.checkerframework.dataflow.analysis.ConditionalTransferResult;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.block.ExceptionBlock;
import org.checkerframework.dataflow.cfg.node.ArrayCreationNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.qual.TerminatesExecution;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFAbstractValue;
import org.checkerframework.framework.source.DiagMessage;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.plumelib.util.CollectionsP;

/** A transfer function that accumulates the names of methods called. */
public class CalledMethodsTransfer extends AccumulationTransfer {

  /**
   * The element for the CalledMethods annotation's value element. Stored in a field in this class
   * to prevent the need to cast to CalledMethods ATF every time it's used.
   */
  // Protected for use by the subclass RLCCalledMethodsTransfer (which is in a different package)
  protected final ExecutableElement calledMethodsValueElement;

  /** The type mirror for {@link Exception}. */
  protected final TypeMirror javaLangExceptionType;

  /** The type mirror for {@link Error}. */
  protected final TypeMirror javaLangErrorType;

  /**
   * True if -AenableWpiForRlc was passed on the command line. See {@link
   * ResourceLeakChecker#ENABLE_WPI_FOR_RLC}.
   */
  private final boolean enableWpiForRlc;

  /**
   * Create a new CalledMethodsTransfer.
   *
   * @param analysis the analysis
   */
  public CalledMethodsTransfer(CalledMethodsAnalysis analysis) {
    super(analysis);
    calledMethodsValueElement =
        ((CalledMethodsAnnotatedTypeFactory) atypeFactory).calledMethodsValueElement;
    enableWpiForRlc = atypeFactory.getChecker().hasOption(ResourceLeakChecker.ENABLE_WPI_FOR_RLC);

    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    javaLangExceptionType =
        env.getTypeUtils().getDeclaredType(ElementUtils.getTypeElement(env, Exception.class));
    javaLangErrorType =
        env.getTypeUtils().getDeclaredType(ElementUtils.getTypeElement(env, Error.class));
  }

  /**
   * @param tree a tree
   * @return false if the Resource Leak Checker is running as one of the upstream checkers and the
   *     -AenableWpiForRlc flag (see {@link ResourceLeakChecker#ENABLE_WPI_FOR_RLC}) is not passed
   *     as a command-line argument; otherwise, the result of the super call
   */
  @Override
  protected boolean shouldPerformWholeProgramInference(Tree tree) {
    if (!isWpiEnabledForRLC()
        && atypeFactory.getCheckerNames().contains(ResourceLeakChecker.class.getCanonicalName())) {
      return false;
    }
    return super.shouldPerformWholeProgramInference(tree);
  }

  /**
   * See {@link ResourceLeakChecker#ENABLE_WPI_FOR_RLC}.
   *
   * @param expressionTree a tree
   * @param lhsTree the left-hand side of an assignment
   * @return false if the Resource Leak Checker is running as one of the upstream checkers and the
   *     -AenableWpiForRlc flag is not passed as a command-line argument; otherwise, the result of
   *     the super call
   */
  @Override
  protected boolean shouldPerformWholeProgramInference(Tree expressionTree, Tree lhsTree) {
    if (!isWpiEnabledForRLC()
        && atypeFactory.getCheckerNames().contains(ResourceLeakChecker.class.getCanonicalName())) {
      return false;
    }
    return super.shouldPerformWholeProgramInference(expressionTree, lhsTree);
  }

  @Override
  public TransferResult<AccumulationValue, AccumulationStore> visitMethodInvocation(
      MethodInvocationNode node, TransferInput<AccumulationValue, AccumulationStore> input) {

    // The call to `super.visitMethodInvocation()` modifies the input store in-place, adding the
    // invoked method's postconditions, which hold only on normal return.  So if we end up needing
    // to create the exceptional stores, then we'll need this copy taken beforehand.
    AccumulationStore inputStore = input.getRegularStore().copy();

    TransferResult<AccumulationValue, AccumulationStore> superResult =
        super.visitMethodInvocation(node, input);

    // Ensure that the result has a store for each possible exception.  This affects the behavior of
    // accumulate(), which will accumulate values into the result's exceptional stores as well.
    Map<TypeMirror, AccumulationStore> exceptionalStores = superResult.getExceptionalStores();
    if (exceptionalStores == null) {
      // The invoked method might have side effects before it throws an exception.  The method call
      // has no value on the exceptional paths.
      inputStore.updateForMethodCall(node, null);
      exceptionalStores = makeExceptionalStores(node, inputStore);
      superResult = superResult.withExceptionalStores(exceptionalStores);
    }

    ExecutableElement method = TreeUtils.elementFromUse(node.getTree());
    handleEnsuresCalledMethodsVarargs(node, method, superResult);
    handleEnsuresCalledMethodsOnException(node, method, exceptionalStores);

    Node receiver = node.getTarget().getReceiver();
    if (receiver != null) {
      String methodName = node.getTarget().getMethod().getSimpleName().toString();
      methodName =
          ((CalledMethodsAnnotatedTypeFactory) atypeFactory)
              .adjustMethodNameUsingValueChecker(methodName, node.getTree());
      accumulate(receiver, superResult, methodName);
    }
    return new ConditionalTransferResult<>(
        superResult.getResultValue(),
        superResult.getThenStore(),
        superResult.getElseStore(),
        exceptionalStores);
  }

  @Override
  public void accumulate(
      Node node, TransferResult<AccumulationValue, AccumulationStore> result, String... values) {
    super.accumulate(node, result, values);

    if (result.getExceptionalStores() == null) {
      return;
    }
    JavaExpression target = JavaExpression.fromNode(node);
    if (CFAbstractStore.canInsertJavaExpression(target)) {
      accumulateInExceptionalStores(target, result, Arrays.asList(values));
    }
  }

  /**
   * Adds the given method names to the estimate for {@code target} in each exceptional store of
   * {@code result}, if it has any, so that a method counts as called even on the paths where it
   * throws an exception. Each exceptional store's new estimate for {@code target} is its previous
   * estimate plus {@code methodNames}.
   *
   * @param target a JavaExpression for which {@code CFAbstractStore.canInsertJavaExpression}
   *     returns true
   * @param result a transfer result
   * @param methodNames names of newly called methods, such as "close"
   */
  protected void accumulateInExceptionalStores(
      JavaExpression target,
      TransferResult<AccumulationValue, AccumulationStore> result,
      List<String> methodNames) {
    Map<TypeMirror, AccumulationStore> exceptionalStores = result.getExceptionalStores();
    if (exceptionalStores == null) {
      return;
    }
    // Do not use the estimate in the regular store:  it can contain facts that hold only on normal
    // return, such as postconditions of the invoked method.
    for (AccumulationStore exceptionalStore : exceptionalStores.values()) {
      updateValueAndInsertIntoStore(exceptionalStore, target, methodNames);
    }
  }

  /**
   * Create a set of stores for the exceptional paths out of the block containing {@code node}. This
   * allows propagation, along those paths, of the fact that the method being invoked in {@code
   * node} was definitely called.
   *
   * @param <V> the type of abstract values
   * @param <S> the type of store
   * @param node a method invocation
   * @param inputStore the regular store of the transfer input associated with the method invocation
   * @return a map from types to stores. The keys are the same keys used by {@link
   *     ExceptionBlock#getExceptionalSuccessors()}. The values are copies of {@code inputStore}.
   */
  public static <V extends CFAbstractValue<V>, S extends CFAbstractStore<V, S>>
      Map<TypeMirror, S> makeExceptionalStores(MethodInvocationNode node, S inputStore) {
    if (!(node.getBlock() instanceof ExceptionBlock block)) {
      // This can happen in some weird (buggy?) cases:
      // see https://github.com/typetools/checker-framework/issues/3585
      return Collections.emptyMap();
    }
    Map<TypeMirror, S> result = new LinkedHashMap<>();
    block.getExceptionalSuccessors().forEach((tm, b) -> result.put(tm, inputStore.copy()));
    return result;
  }

  /**
   * Update the types of varargs parameters passed to a method with an {@link
   * EnsuresCalledMethodsVarargs} annotation. This method is a no-op if no such annotation is
   * present.
   *
   * @param node the method invocation node
   * @param elt the method being invoked
   * @param result the current result
   */
  @SuppressWarnings("deprecation") // EnsuresCalledMethodsVarArgs
  private void handleEnsuresCalledMethodsVarargs(
      MethodInvocationNode node,
      ExecutableElement elt,
      TransferResult<AccumulationValue, AccumulationStore> result) {
    AnnotationMirror annot = atypeFactory.getDeclAnnotation(elt, EnsuresCalledMethodsVarargs.class);
    if (annot == null) {
      return;
    }
    List<String> ensuredMethodNames =
        AnnotationUtils.getElementValueArray(
            annot,
            ((CalledMethodsAnnotatedTypeFactory) atypeFactory)
                .ensuresCalledMethodsVarargsValueElement,
            String.class);
    List<? extends VariableElement> parameters = elt.getParameters();
    int varArgsPos = parameters.size() - 1;
    Node varArgActual = node.getArguments().get(varArgsPos);
    // In the CFG, explicit passing of multiple arguments in the varargs position is represented
    // via an ArrayCreationNode.  This is the only case we handle for now.
    if (varArgActual instanceof ArrayCreationNode arrayCreationNode) {
      // add in the called method to all the vararg arguments
      AccumulationStore thenStore = result.getThenStore();
      AccumulationStore elseStore = result.getElseStore();
      for (Node arg : arrayCreationNode.getInitializers()) {
        AnnotatedTypeMirror currentType = atypeFactory.getAnnotatedType(arg.getTree());
        AnnotationMirror newType = getUpdatedCalledMethodsType(currentType, ensuredMethodNames);
        if (newType == null) {
          continue;
        }

        JavaExpression receiverReceiver = JavaExpression.fromNode(arg);
        thenStore.insertValue(receiverReceiver, newType);
        elseStore.insertValue(receiverReceiver, newType);
      }
    }
  }

  /**
   * Update the given {@code exceptionalStores} for the {@link
   * org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethodsOnException} annotations
   * written on the given {@code method}. This method updates the stores only if one of the
   * following holds:
   *
   * <ul>
   *   <li>{@link MethodInvocationNode#getSuppressingExceptionTypes()} is empty, or
   *   <li>{@code method} is not annotated with {@link TerminatesExecution}, and the analysis
   *       ignores every exception that the invocation might throw and that is not an {@link
   *       Exception}.
   * </ul>
   *
   * @param node a method invocation
   * @param method the method being invoked
   * @param exceptionalStores the stores to update
   */
  private void handleEnsuresCalledMethodsOnException(
      MethodInvocationNode node,
      ExecutableElement method,
      Map<TypeMirror, AccumulationStore> exceptionalStores) {
    Types types = atypeFactory.getProcessingEnv().getTypeUtils();
    CalledMethodsAnnotatedTypeFactory cmAtf = (CalledMethodsAnnotatedTypeFactory) atypeFactory;
    // Control flows along an edge labeled by one of node.getSuppressingExceptionTypes() when the
    // invocation throws an exception of any type, even one that is not an Exception, so the
    // postcondition might not hold on that edge.  But the analysis does not follow the edges that
    // it ignores, so it assumes that the invocation does not throw an exception that it ignores.
    // So the postcondition holds on such an edge if the analysis ignores each type that the
    // invocation might throw and that is not an Exception:  Error, which every invocation might
    // throw, and each such type in the throws clause of the method.  That assumption does not
    // apply to a method that terminates execution:  the CFG keeps the edges labeled by one of
    // node.getSuppressingExceptionTypes() even if the analysis ignores every exception that the
    // method might throw.
    //
    // Every exceptional edge of an invocation that has such edges leads to the same node, an
    // AddSuppressedMarkerNode, where the analysis merges the stores of all the edges.  So if the
    // postcondition might not hold on such an edge, this method does not apply it on any edge.
    boolean holdsOnExceptionalEdges =
        node.getSuppressingExceptionTypes().isEmpty()
            || (atypeFactory.getDeclAnnotation(method, TerminatesExecution.class) == null
                && cmAtf.isIgnoredExceptionType(javaLangErrorType)
                && CollectionsP.allMatch(
                    method.getThrownTypes(),
                    t ->
                        types.isSubtype(types.erasure(t), javaLangExceptionType)
                            || cmAtf.isIgnoredExceptionType(t)));
    for (EnsuresCalledMethodOnExceptionContract postcond :
        cmAtf.getExceptionalPostconditions(method)) {
      JavaExpression e;
      try {
        e =
            StringToJavaExpression.atMethodInvocation(
                postcond.expression(), node.getTree(), atypeFactory.getChecker());
      } catch (JavaExpressionParseException ex) {
        if (ex.isFlowParseError()) {
          Object[] args = new Object[ex.args.length + 1];
          args[0] = ElementUtils.getSimpleSignature(method);
          System.arraycopy(ex.args, 0, args, 1, ex.args.length);
          atypeFactory
              .getChecker()
              .reportError(node.getTree(), "flowexpr.parse.error.postcondition", args);
        } else {
          atypeFactory.getChecker().report(node.getTree(), new DiagMessage(ex));
        }
        // Skip this malformed postcondition and move on to the others.  Dropping it only removes
        // facts from the store, which is conservative.
        continue;
      }

      // NOTE: this code is a little inefficient; it creates a single-method annotation and
      // calls `insertOrRefine` in a loop.  Even worse, this code appears within a loop.
      // For now we aren't too worried about it, since the number of
      // EnsuresCalledMethodsOnException annotations should be small.
      if (!holdsOnExceptionalEdges) {
        continue;
      }
      AnnotationMirror calledMethod = atypeFactory.createAccumulatorAnnotation(postcond.method());
      for (Map.Entry<TypeMirror, AccumulationStore> successor : exceptionalStores.entrySet()) {
        TypeMirror caughtException = successor.getKey();
        // The label of an exceptional edge is the type of the thrown exception, except for an edge
        // labeled by one of node.getSuppressingExceptionTypes(), whose label is the type of the
        // primary exception, which might not be an Exception.  The postcondition holds on each
        // such edge (see `holdsOnExceptionalEdges`).  On any other edge, this test restricts the
        // postcondition to Exceptions, as @EnsuresCalledMethodsOnException specifies.
        if (types.isSubtype(caughtException, javaLangExceptionType)
            || CollectionsP.anyMatch(
                node.getSuppressingExceptionTypes(), t -> types.isSameType(t, caughtException))) {
          AccumulationStore resultStore = successor.getValue();
          resultStore.insertOrRefine(e, calledMethod);
        }
      }
    }
  }

  /**
   * Extract the current called-methods type from {@code currentType}, and then add each element of
   * {@code methodNames} to it, and return the result. This method is similar to GLB, but should be
   * used when the new methods come from a source other than a {@code CalledMethods} annotation.
   *
   * @param currentType the current type in the called-methods hierarchy
   * @param methodNames the names of the new methods to add to the type
   * @return the new annotation to be added to the type, or null if the current type cannot be
   *     converted to an accumulator annotation
   */
  private @Nullable AnnotationMirror getUpdatedCalledMethodsType(
      AnnotatedTypeMirror currentType, List<String> methodNames) {
    AnnotationMirror type;
    if (currentType == null || !currentType.hasPrimaryAnnotationInHierarchy(atypeFactory.top)) {
      type = atypeFactory.top;
    } else {
      type = currentType.getPrimaryAnnotationInHierarchy(atypeFactory.top);
    }

    // Don't attempt to strengthen @CalledMethodsPredicate annotations, because that would
    // require reasoning about the predicate itself. Instead, start over from top.
    if (AnnotationUtils.areSameByName(
        type, "org.checkerframework.checker.calledmethods.qual.CalledMethodsPredicate")) {
      type = atypeFactory.top;
    }

    if (AnnotationUtils.areSame(type, atypeFactory.bottom)) {
      return null;
    }

    List<String> currentMethods =
        AnnotationUtils.getElementValueArray(type, calledMethodsValueElement, String.class);
    List<String> newList = CollectionsP.concatenate(currentMethods, methodNames);

    return atypeFactory.createAccumulatorAnnotation(newList);
  }

  /**
   * Checks if WPI is enabled for the Resource Leak Checker inference. See {@link
   * ResourceLeakChecker#ENABLE_WPI_FOR_RLC}.
   *
   * @return true if WPI is enabled for the Resource Leak Checker
   */
  protected boolean isWpiEnabledForRLC() {
    return enableWpiForRlc;
  }
}
