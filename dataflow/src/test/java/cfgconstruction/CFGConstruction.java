package cfgconstruction;

import com.sun.source.tree.TryTree;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.ExceptionBlock;
import org.checkerframework.dataflow.cfg.node.CatchMarkerNode;
import org.checkerframework.dataflow.cfg.node.MarkerNode;
import org.checkerframework.dataflow.cfg.node.MethodAccessNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.cfg.visualize.CFGVisualizeLauncher;
import org.checkerframework.javacutil.TreeUtils;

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

    // The implicit close() call of a try-with-resources statement throws the checked exceptions in
    // the effective throws clause of close(), as a member of the resource's type.
    for (String methodName :
        List.of(
            "closeInheritedFromTwoInterfaces",
            "closeOfAbstractClassAndInterface",
            "closeOfParameterizedType",
            "closeOfTwoTypeVariables")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      checkCallThrowsNoCheckedException(cfg, "close", methodName);
    }
    for (String methodName :
        List.of(
            "closeOfParameterizedTypeThrowingIOException",
            "closeOfSameTypeVariable",
            "closeOfOverridingDeclaration")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      checkCallThrowsCheckedExceptionTo(cfg, "close", "java.io.IOException", methodName);
    }

    // An explicit call or object creation throws the checked exceptions in the throws clause of the
    // method or constructor, as a member of the receiver's type and with the type arguments of the
    // call substituted for type variables.
    Map<String, String> calleeNames =
        Map.of(
            "explicitCloseOfParameterizedType", "close",
            "callOfMethodThrowingInferredTypeVariable", "throwsTypeVariable",
            "constructorOfParameterizedType", "<init>");
    for (Map.Entry<String, String> entry : calleeNames.entrySet()) {
      String methodName = entry.getKey();
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      checkCallThrowsNoCheckedException(cfg, entry.getValue(), methodName);
    }
    String explicitCloseMethodName = "explicitCloseOfParameterizedTypeThrowingIOException";
    cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, explicitCloseMethodName, clazz, null);
    cfg.checkInvariants();
    checkCallThrowsCheckedExceptionTo(cfg, "close", "java.io.IOException", explicitCloseMethodName);

    // In an enhanced for loop over an Iterable<Integer>, next() returns Integer, so the assignment
    // to an int loop variable unboxes it by calling intValue().  That holds even if iterator()
    // returns a type variable, and if the element type is a wildcard such as `? extends Integer`.
    for (String methodName :
        List.of(
            "enhancedForUnboxing",
            "enhancedForUnboxingIteratorTypeVariable",
            "enhancedForUnboxingWildcard")) {
      cfg = CFGVisualizeLauncher.generateMethodCFG(inputFile, methodName, clazz, null);
      cfg.checkInvariants();
      if (!hasMethodAccess(cfg, "intValue")) {
        throw new Error(
            "Expected the enhanced for loop in "
                + methodName
                + " to unbox each element by calling intValue()");
      }
    }
  }

  /**
   * Throws an Error unless some invocation of {@code calleeName} in {@code cfg} has an exceptional
   * successor, for a checked exception, that is the catch block for {@code catchTypeName}, and
   * every checked exception that an invocation of {@code calleeName} in {@code cfg} throws is
   * {@code catchTypeName} or a type variable whose upper bound is {@code catchTypeName}. So a type
   * variable whose bound is a supertype of {@code catchTypeName}, such as {@code E extends
   * Exception}, does not satisfy this method, even though its exceptional edges reach the catch
   * block for {@code catchTypeName}.
   *
   * @param cfg a control flow graph
   * @param calleeName the name of the invoked method, such as {@code "close"}, or {@code "<init>"}
   *     for a constructor
   * @param catchTypeName the name of the type that the catch block catches, such as {@code
   *     "java.io.IOException"}
   * @param methodName the name of the method whose control flow graph is {@code cfg}; used for
   *     diagnostics
   */
  private static void checkCallThrowsCheckedExceptionTo(
      ControlFlowGraph cfg, String calleeName, String catchTypeName, String methodName) {
    Set<String> uncheckedTypeNames = Set.of("java.lang.RuntimeException", "java.lang.Error");
    boolean reachesCatchBlock = false;
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && invokes(exceptionBlock.getNode(), calleeName)) {
        for (Map.Entry<TypeMirror, Set<Block>> entry :
            exceptionBlock.getExceptionalSuccessors().entrySet()) {
          TypeMirror thrownType = entry.getKey();
          if (uncheckedTypeNames.contains(thrownType.toString())) {
            continue;
          }
          TypeMirror thrownClass =
              thrownType instanceof TypeVariable typeVariable
                  ? typeVariable.getUpperBound()
                  : thrownType;
          if (!catchTypeName.equals(thrownClass.toString())) {
            throw new Error(
                "Expected "
                    + calleeName
                    + " in "
                    + methodName
                    + " to throw only the checked exception "
                    + catchTypeName
                    + ", found "
                    + thrownType
                    + " with bound "
                    + thrownClass);
          }
          for (Block successor : entry.getValue()) {
            if (catchTypeName.equals(catchTypeName(successor))) {
              reachesCatchBlock = true;
            }
          }
        }
      }
    }
    if (reachesCatchBlock) {
      return;
    }
    throw new Error(
        "Expected "
            + calleeName
            + " in "
            + methodName
            + " to throw a checked exception to the catch block for "
            + catchTypeName);
  }

  /**
   * Throws an Error unless {@code cfg} contains an invocation of {@code calleeName} and no such
   * invocation has an exceptional successor for a checked exception.
   *
   * @param cfg a control flow graph
   * @param calleeName the name of the invoked method, such as {@code "close"}, or {@code "<init>"}
   *     for a constructor
   * @param methodName the name of the method whose control flow graph is {@code cfg}; used for
   *     diagnostics
   */
  private static void checkCallThrowsNoCheckedException(
      ControlFlowGraph cfg, String calleeName, String methodName) {
    Set<String> uncheckedTypeNames = Set.of("java.lang.RuntimeException", "java.lang.Error");
    int numCalls = 0;
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && invokes(exceptionBlock.getNode(), calleeName)) {
        numCalls++;
        for (TypeMirror thrownType : exceptionBlock.getExceptionalSuccessors().keySet()) {
          if (!uncheckedTypeNames.contains(thrownType.toString())) {
            throw new Error(
                "Expected no checked exception from "
                    + calleeName
                    + " in "
                    + methodName
                    + ", found "
                    + thrownType);
          }
        }
      }
    }
    if (numCalls == 0) {
      throw new Error("Expected an invocation of " + calleeName + " in " + methodName);
    }
  }

  /**
   * Returns true if {@code node} invokes a method or constructor named {@code calleeName}.
   *
   * @param node a node
   * @param calleeName the name of a method, such as {@code "close"}, or {@code "<init>"} for a
   *     constructor
   * @return true if {@code node} is a method invocation or object creation that invokes a method or
   *     constructor named {@code calleeName}
   */
  private static boolean invokes(Node node, String calleeName) {
    ExecutableElement callee;
    if (node instanceof MethodInvocationNode call) {
      callee = call.getTarget().getMethod();
    } else if (node instanceof ObjectCreationNode creation) {
      callee = TreeUtils.elementFromUse(creation.getTree());
    } else {
      return false;
    }
    return callee.getSimpleName().contentEquals(calleeName);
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
   * each to a different catch block, namely the one that catches that type.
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
    for (ExceptionBlock copyEnd : copyEnds) {
      for (Map.Entry<TypeMirror, Set<Block>> entry :
          copyEnd.getExceptionalSuccessors().entrySet()) {
        String typeName = entry.getKey().toString();
        Block handler = entry.getValue().iterator().next();
        String catchTypeName = catchTypeName(handler);
        if (!typeName.equals(catchTypeName)) {
          throw new Error(
              "Expected rethrow of " + typeName + " to its catch block, found " + handler);
        }
      }
    }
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
