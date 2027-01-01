package cfgconstruction;

import com.sun.source.tree.TryTree;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.UnionType;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.BackwardAnalysisImpl;
import org.checkerframework.dataflow.analysis.UnusedAbstractValue;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.ExceptionBlock;
import org.checkerframework.dataflow.cfg.block.RegularBlock;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.CatchMarkerNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MarkerNode;
import org.checkerframework.dataflow.cfg.node.MethodAccessNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.WideningConversionNode;
import org.checkerframework.dataflow.cfg.visualize.CFGVisualizeLauncher;
import org.checkerframework.dataflow.livevariable.LiveVarStore;
import org.checkerframework.dataflow.livevariable.LiveVarTransfer;

public class CFGConstruction {

  /** Do not instantiate. */
  private CFGConstruction() {
    throw new Error("Do not instantiate");
  }

  public static void main(String[] args) {

    String inputFile = "Test.java";
    String clazz = "Test";

    ControlFlowGraph cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "manyNestedTryFinallyBlocks", clazz, /* analysis= */ null);
    cfg.checkInvariants();

    // The CFG builder translates the finally block several times, but the CFG lists each lambda
    // and class declaration in it once, so that each is analyzed once.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "lambdaAndClassInFinallyBlock", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    if (cfg.getDeclaredLambdas().size() != 1) {
      throw new Error("Expected 1 declared lambda, found " + cfg.getDeclaredLambdas());
    }
    if (cfg.getDeclaredClasses().size() != 1) {
      throw new Error("Expected 1 declared class, found " + cfg.getDeclaredClasses());
    }

    // Each exception type gets its own exceptional finally-block copy, because each goes to a
    // different catch block.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "finallyCopyForEachCatchBlock", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    List<ExceptionBlock> copyEnds = exceptionalCopyEnds(cfg);
    if (copyEnds.size() != 3) {
      throw new Error("Expected 3 exceptional copies, found " + copyEnds.size());
    }
    checkRethrowsToDistinctHandlers(copyEnds);

    // After the budget for extra exceptional copies of finally blocks is used up, the exception
    // types share one copy, which rethrows each of them to its own catch block.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "finallyCopyAfterBudgetIsUsedUp", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    copyEnds = exceptionalCopyEnds(cfg);
    if (copyEnds.size() != 1) {
      throw new Error("Expected 1 shared exceptional copy, found " + copyEnds.size());
    }
    checkRethrowsToDistinctHandlers(copyEnds);

    checkBackwardStoreAlongSeveralLabels(inputFile, clazz);

    // When a union type is thrown, each of its alternatives goes through the try frames on its
    // own, so an alternative that a catch block catches does not reach an enclosing finally block.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "rethrowUnionPartlyCaught", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    Set<String> escaping = typesToExceptionalExit(cfg);
    if (!escaping.contains("Test.ExceptionB") || escaping.contains("Test.ExceptionA")) {
      throw new Error(
          "Expected Test.ExceptionB but not Test.ExceptionA to reach the exceptional exit, found "
              + escaping);
    }

    // In an enhanced for loop over an Iterable<Integer>, next() returns Integer, so the assignment
    // to an int loop variable unboxes it by calling intValue().  That holds even if iterator()
    // returns a type variable, if the element type is a wildcard such as `? extends Integer`, and
    // if the element type is a wildcard such as `? extends N` where N is a type variable whose
    // upper bound is Integer, and if iterator() returns a raw Iterator and the element type is the
    // capture of a wildcard whose type parameter's upper bound is Integer or `Integer &
    // Serializable`.
    for (String methodName :
        List.of(
            "enhancedForUnboxing",
            "enhancedForUnboxingIteratorTypeVariable",
            "enhancedForUnboxingWildcard",
            "enhancedForUnboxingTypeVariableWildcard",
            "enhancedForUnboxingRawIterator",
            "enhancedForUnboxingRawIteratorTypeVariable",
            "enhancedForUnboxingRawIteratorIntersectionBound")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      if (!hasUnboxedNextAssignment(cfg, "x")) {
        throw new Error(
            "Expected the enhanced for loop in "
                + methodName
                + " to assign to x the result of calling intValue() on the result of next()");
      }
    }
    // In enhancedForUnboxingWildcard and enhancedForUnboxingTypeVariableWildcard, the loop variable
    // is a long, so the loop widens the unboxed element to long.  The receiver of intValue() is the
    // result of next(), whose type is the upper bound of the wildcard.
    for (Map.Entry<String, String> methodAndReceiverType :
        Map.of(
                "enhancedForUnboxingWildcard", "java.lang.Integer",
                "enhancedForUnboxingTypeVariableWildcard", "N")
            .entrySet()) {
      String methodName = methodAndReceiverType.getKey();
      String receiverType = methodAndReceiverType.getValue();
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      if (!hasWidenedIntValueAssignment(cfg, "x", TypeKind.LONG, receiverType)) {
        throw new Error(
            "Expected the enhanced for loop in "
                + methodName
                + " to assign to x the widening to long of an intValue() call on a "
                + receiverType);
      }
    }

    // In an enhanced for loop whose loop variable has the type N, a type variable whose upper
    // bound is Integer, the loop does not unbox the element.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "enhancedForTypeVariableWildcard", clazz, null);
    cfg.checkInvariants();
    if (hasMethodAccess(cfg, "intValue")) {
      throw new Error(
          "Expected the enhanced for loop in enhancedForTypeVariableWildcard not to call"
              + " intValue()");
    }
    List<String> typeVariableNextTypes = invocationTypes(cfg, "next");
    if (!typeVariableNextTypes.equals(List.of("N"))) {
      throw new Error(
          "Expected the enhanced for loop in enhancedForTypeVariableWildcard to call next() once"
              + " with type N, found "
              + typeVariableNextTypes);
    }

    // In an enhanced for loop over an iterable whose element type is a wildcard with a lower bound
    // or no bound, next() returns the upper bound of the type parameter, not the lower bound.
    for (String methodName : List.of("enhancedForSuperWildcard", "enhancedForUnboundedWildcard")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      List<String> nextTypes = invocationTypes(cfg, "next");
      if (!nextTypes.equals(List.of("java.lang.Number"))) {
        throw new Error(
            "Expected the enhanced for loop in "
                + methodName
                + " to call next() once with type java.lang.Number, found "
                + nextTypes);
      }
    }

    // In an enhanced for loop over a raw iterable whose iterator() returns a type variable whose
    // erasure is not an Iterator, the loop's iterator has the raw type Iterator, so next() returns
    // Object.
    for (String methodName :
        List.of(
            "enhancedForErasedIteratorNotIterator",
            "enhancedForErasedIteratorNotIteratorMultiCatch")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      List<String> nextTypes = invocationTypes(cfg, "next");
      if (!nextTypes.equals(List.of("java.lang.Object"))) {
        throw new Error(
            "Expected the enhanced for loop in "
                + methodName
                + " to call next() once with type java.lang.Object, found "
                + nextTypes);
      }
    }

    // An infinite loop that evaluates no expression is a single empty block whose successor is
    // itself, no matter how many empty blocks the loop's statements create.
    for (String methodName :
        List.of(
            "emptyInfiniteLoop",
            "continueInfiniteLoop",
            "nestedContinueInfiniteLoop",
            "continueInfiniteLoopAfterIf")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      List<Block> emptyBlocks = emptyRegularBlocks(cfg);
      if (emptyBlocks.size() != 1) {
        throw new Error(
            "Expected 1 empty block in " + methodName + ", found " + emptyBlocks.size());
      }
      Block loop = emptyBlocks.get(0);
      if (!loop.getSuccessors().equals(Set.of(loop))) {
        throw new Error(
            "Expected the empty block in "
                + methodName
                + " to be its own successor, found "
                + loop.getSuccessors());
      }
    }
  }

  /**
   * Returns the regular blocks of {@code cfg} that contain no node.
   *
   * @param cfg a control flow graph
   * @return the regular blocks of {@code cfg} that contain no node
   */
  private static List<Block> emptyRegularBlocks(ControlFlowGraph cfg) {
    List<Block> result = new ArrayList<>();
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof RegularBlock && block.getNodes().isEmpty()) {
        result.add(block);
      }
    }
    return result;
  }

  /**
   * Returns true if {@code cfg} contains an assignment to the variable {@code varName} of a call to
   * {@code intValue()} whose receiver is the result of a call to {@code next()}, or of a widening
   * conversion of such a call.
   *
   * @param cfg a control flow graph
   * @param varName the name of the assigned variable
   * @return true if {@code cfg} contains the described assignment
   */
  private static boolean hasUnboxedNextAssignment(ControlFlowGraph cfg, String varName) {
    for (Node node : cfg.getAllNodes()) {
      if (node instanceof AssignmentNode assignment
          && assignment.getTarget() instanceof LocalVariableNode target
          && target.getName().equals(varName)) {
        Node expression = assignment.getExpression();
        if (expression instanceof WideningConversionNode widening) {
          expression = widening.getOperand();
        }
        if (isIntValueOfNext(expression)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns true if {@code node} is a call to {@code intValue()} that returns an int and whose
   * receiver is the result of a call to {@code next()}.
   *
   * @param node a node
   * @return true if {@code node} is a call to {@code intValue()} on the result of {@code next()}
   */
  private static boolean isIntValueOfNext(Node node) {
    return node instanceof MethodInvocationNode invocation
        && invocation.getTarget().getMethod().getSimpleName().contentEquals("intValue")
        && invocation.getType().getKind() == TypeKind.INT
        && invocation.getTarget().getReceiver() instanceof MethodInvocationNode receiver
        && receiver.getTarget().getMethod().getSimpleName().contentEquals("next");
  }

  /**
   * Returns true if {@code cfg} contains an assignment to the variable {@code varName} of a
   * widening conversion to {@code widenedKind} of a call to {@code intValue()} whose receiver is
   * the result of a call to {@code next()} and has the type {@code receiverType}.
   *
   * @param cfg a control flow graph
   * @param varName the name of the assigned variable
   * @param widenedKind the kind of the type that the unboxed value is widened to
   * @param receiverType the type of the receiver of {@code intValue()}, such as "java.lang.Integer"
   *     or the name of a type variable such as "N"
   * @return true if {@code cfg} contains the described assignment
   */
  private static boolean hasWidenedIntValueAssignment(
      ControlFlowGraph cfg, String varName, TypeKind widenedKind, String receiverType) {
    for (Node node : cfg.getAllNodes()) {
      if (node instanceof AssignmentNode assignment
          && assignment.getTarget() instanceof LocalVariableNode target
          && target.getName().equals(varName)
          && assignment.getExpression() instanceof WideningConversionNode widening
          && widening.getType().getKind() == widenedKind
          && isIntValueOfNext(widening.getOperand())
          && ((MethodInvocationNode) widening.getOperand())
              .getTarget()
              .getReceiver()
              .getType()
              .toString()
              .equals(receiverType)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the types of the calls in {@code cfg} to a method named {@code methodName}, in the
   * order that {@link ControlFlowGraph#getAllNodes} returns them.
   *
   * @param cfg a control flow graph
   * @param methodName the simple name of a method, such as "next"
   * @return the types, such as "java.lang.Number", of the calls in {@code cfg} to a method named
   *     {@code methodName}
   */
  private static List<String> invocationTypes(ControlFlowGraph cfg, String methodName) {
    List<String> result = new ArrayList<>();
    for (Node node : cfg.getAllNodes()) {
      if (node instanceof MethodInvocationNode invocation
          && invocation.getTarget().getMethod().getSimpleName().contentEquals(methodName)) {
        result.add(invocation.getType().toString());
      }
    }
    return result;
  }

  /**
   * Returns true if {@code cfg} contains an access of a method named {@code methodName}.
   *
   * @param cfg a control flow graph
   * @param methodName the simple name of a method, such as "intValue"
   * @return true if {@code cfg} contains an access of a method named {@code methodName}
   */
  private static boolean hasMethodAccess(ControlFlowGraph cfg, String methodName) {
    for (Node node : cfg.getAllNodes()) {
      if (node instanceof MethodAccessNode methodAccess
          && methodAccess.getMethod().getSimpleName().contentEquals(methodName)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the name of each exception type for which some block of {@code cfg} has an exceptional
   * edge to the exceptional exit block of {@code cfg}. If the type of such an edge is a union type,
   * then the result contains the name of each alternative of the union type, not the name of the
   * union type itself.
   *
   * @param cfg a control flow graph
   * @return the name of each exception type, such as "java.lang.RuntimeException", for which some
   *     block of {@code cfg} has an exceptional edge to the exceptional exit block of {@code cfg}
   */
  private static Set<String> typesToExceptionalExit(ControlFlowGraph cfg) {
    Block exceptionalExit = cfg.getExceptionalExitBlock();
    Set<String> result = new HashSet<>();
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock) {
        for (Map.Entry<TypeMirror, Set<Block>> entry :
            exceptionBlock.getExceptionalSuccessors().entrySet()) {
          if (entry.getValue().contains(exceptionalExit)) {
            TypeMirror type = entry.getKey();
            if (type.getKind() == TypeKind.UNION) {
              for (TypeMirror alternative : ((UnionType) type).getAlternatives()) {
                result.add(alternative.toString());
              }
            } else {
              result.add(type.toString());
            }
          }
        }
      }
    }
    return result;
  }

  /**
   * Returns the blocks that end the exceptional finally-block copies whose original finally block
   * assigns {@code finished}. Each such block rethrows the exceptions that its copy handles.
   *
   * @param cfg a control flow graph
   * @return the blocks whose node is the marker at the end of an exceptional finally-block copy
   *     whose original finally block assigns {@code finished}
   */
  private static List<ExceptionBlock> exceptionalCopyEnds(ControlFlowGraph cfg) {
    List<ExceptionBlock> result = new ArrayList<>();
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof MarkerNode marker
          && marker.getMessage().startsWith("end of finally block for ")
          && marker.getTree() instanceof TryTree tryTree
          && tryTree.getFinallyBlock() != null
          && tryTree.getFinallyBlock().toString().contains("finished = true")) {
        result.add(exceptionBlock);
      }
    }
    return result;
  }

  /**
   * Checks that the given blocks together rethrow exactly IOException, RuntimeException, and Error,
   * each to a different catch block.
   *
   * @param copyEnds the blocks that end the exceptional finally-block copies of an original finally
   *     block
   */
  private static void checkRethrowsToDistinctHandlers(List<ExceptionBlock> copyEnds) {
    Set<String> typeNames = new HashSet<>();
    Set<Block> handlers = new HashSet<>();
    int numEdges = 0;
    for (ExceptionBlock copyEnd : copyEnds) {
      for (Map.Entry<TypeMirror, Set<Block>> entry :
          copyEnd.getExceptionalSuccessors().entrySet()) {
        typeNames.add(entry.getKey().toString());
        if (entry.getValue().size() != 1) {
          throw new Error(
              "Expected 1 successor for " + entry.getKey() + ", found " + entry.getValue());
        }
        handlers.addAll(entry.getValue());
        numEdges++;
      }
    }
    Set<String> expectedTypeNames =
        Set.of("java.io.IOException", "java.lang.RuntimeException", "java.lang.Error");
    if (!typeNames.equals(expectedTypeNames) || numEdges != 3) {
      throw new Error("Expected rethrows of " + expectedTypeNames + ", found " + typeNames);
    }
    if (handlers.size() != 3) {
      throw new Error("Expected rethrows to 3 different catch blocks, found " + handlers);
    }
    for (Block handler : handlers) {
      if (handler.getType() == Block.BlockType.SPECIAL_BLOCK) {
        throw new Error("Expected rethrows to catch blocks, found " + handler);
      }
    }
  }

  /**
   * Throws an Error unless a backward analysis propagates a store along the exceptional edges from
   * a call to a catch block when it ignores some, but not all, of the labels of those edges, and
   * does not propagate it when it ignores all of them.
   *
   * <p>The analysis is a live-variable analysis of method {@code backwardStoreAlongSeveralLabels},
   * which ignores each label of an edge from the call of {@code mightThrow()} to the catch block
   * except one. Each label is retained in turn. Variable {@code y}, which the catch block reads,
   * must be live before the call. A final analysis ignores every label of those edges; then no
   * variable is live before the call.
   *
   * @param inputFile the file that contains class {@code clazz}
   * @param clazz the name of the class that declares {@code backwardStoreAlongSeveralLabels}
   */
  private static void checkBackwardStoreAlongSeveralLabels(String inputFile, String clazz) {
    String methodName = "backwardStoreAlongSeveralLabels";
    ControlFlowGraph cfg =
        CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, /* analysis= */ null);
    cfg.checkInvariants();
    List<String> labels = new ArrayList<>();
    for (Map.Entry<TypeMirror, Set<Block>> entry :
        callBlock(cfg, "mightThrow").getExceptionalSuccessors().entrySet()) {
      for (Block successor : entry.getValue()) {
        if ("java.lang.Exception".equals(catchTypeName(successor))) {
          labels.add(entry.getKey().toString());
        }
      }
    }
    if (labels.size() < 2) {
      throw new Error("Expected at least 2 edges from mightThrow() to the catch block: " + labels);
    }
    // Retain each label in turn, so that the test fails if the analysis examines only some of the
    // labels, such as the last one.
    for (String retainedLabel : labels) {
      Set<String> ignoredLabels = new HashSet<>(labels);
      ignoredLabels.remove(retainedLabel);
      LiveVarStore store =
          liveVariablesBeforeMightThrow(inputFile, clazz, methodName, ignoredLabels);
      if (store == null || !store.toString().equals("[y]")) {
        throw new Error(
            "Expected y to be live before the call of mightThrow(), when the analysis ignores "
                + ignoredLabels
                + ", found "
                + store);
      }
    }

    // If the analysis ignores every label, then it does not propagate the store along the edges,
    // and y is not live before the call.
    Set<String> allLabels = new HashSet<>(labels);
    LiveVarStore store = liveVariablesBeforeMightThrow(inputFile, clazz, methodName, allLabels);
    if (store == null || !store.toString().equals("[]")) {
      throw new Error(
          "Expected no variable to be live before the call of mightThrow(), when the analysis"
              + " ignores "
              + allLabels
              + ", found "
              + store);
    }
  }

  /**
   * Runs a live-variable analysis of the given method, which ignores the exceptional edges with the
   * given labels, and returns the store before the call of {@code mightThrow()}.
   *
   * @param inputFile the file that contains class {@code clazz}
   * @param clazz the name of the class that declares the method
   * @param methodName the name of the method to analyze
   * @param ignoredLabels the labels of the exceptional edges that the analysis ignores
   * @return the store before the call of {@code mightThrow()}
   */
  private static @Nullable LiveVarStore liveVariablesBeforeMightThrow(
      String inputFile, String clazz, String methodName, Set<String> ignoredLabels) {
    BackwardAnalysisImpl<UnusedAbstractValue, LiveVarStore, LiveVarTransfer> analysis =
        new BackwardAnalysisImpl<>(new LiveVarTransfer()) {
          @Override
          protected boolean isIgnoredExceptionType(TypeMirror exceptionType) {
            return ignoredLabels.contains(exceptionType.toString());
          }
        };
    ControlFlowGraph cfg =
        CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, analysis);
    return analysis.getResult().getStoreBefore(callBlock(cfg, "mightThrow").getNode());
  }

  /**
   * Returns the block of the call of the method named {@code methodName} in {@code cfg}.
   *
   * @param cfg a control flow graph that contains exactly one call of the method
   * @param methodName the simple name of a method, such as "mightThrow"
   * @return the block of the call of the method named {@code methodName} in {@code cfg}
   */
  private static ExceptionBlock callBlock(ControlFlowGraph cfg, String methodName) {
    @Nullable ExceptionBlock result = null;
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof MethodInvocationNode call
          && call.getTarget().getMethod().getSimpleName().contentEquals(methodName)) {
        if (result != null) {
          throw new Error("Expected 1 call of " + methodName + ", found more");
        }
        result = exceptionBlock;
      }
    }
    if (result == null) {
      throw new Error("Expected a call of " + methodName);
    }
    return result;
  }

  /**
   * Returns the name of the type caught by the catch block that starts with the given block.
   *
   * @param handler a block
   * @return the name of the type caught by the catch block that starts with {@code handler}, or
   *     null if {@code handler} does not start a catch block
   */
  private static @Nullable String catchTypeName(Block handler) {
    List<Node> nodes = handler.getNodes();
    if (!nodes.isEmpty()
        && nodes.get(0) instanceof CatchMarkerNode marker
        && marker.getMessage().startsWith("start of catch block for ")) {
      return marker.getCatchType().toString();
    }
    return null;
  }
}
