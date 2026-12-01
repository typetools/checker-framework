package cfgconstruction;

import com.sun.source.tree.TryTree;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.ExceptionBlock;
import org.checkerframework.dataflow.cfg.node.MarkerNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.visualize.CFGVisualizeLauncher;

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

    // If a resource's type inherits several abstract close() methods, the implicit close() call
    // may throw only the checked exceptions that all of them may throw.
    cfg =
        CFGVisualizeLauncher.generateMethodCFG(
            inputFile, "closeInheritedFromTwoInterfaces", clazz, /* analysis= */ null);
    cfg.checkInvariants();
    checkCloseThrowsNoCheckedException(cfg);
  }

  /**
   * Throws an Error unless {@code cfg} contains a call to {@code close()} and no such call has an
   * exceptional successor for a checked exception.
   *
   * @param cfg a control flow graph
   */
  private static void checkCloseThrowsNoCheckedException(ControlFlowGraph cfg) {
    Set<String> uncheckedTypeNames = Set.of("java.lang.RuntimeException", "java.lang.Error");
    int numCloseCalls = 0;
    for (Block block : cfg.getAllBlocks()) {
      if (block instanceof ExceptionBlock exceptionBlock
          && exceptionBlock.getNode() instanceof MethodInvocationNode call
          && call.getTarget().getMethod().getSimpleName().contentEquals("close")) {
        numCloseCalls++;
        for (TypeMirror thrownType : exceptionBlock.getExceptionalSuccessors().keySet()) {
          if (!uncheckedTypeNames.contains(thrownType.toString())) {
            throw new Error("Expected no checked exception from close(), found " + thrownType);
          }
        }
      }
    }
    if (numCloseCalls == 0) {
      throw new Error("Expected a call to close()");
    }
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
}
