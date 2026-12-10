package org.checkerframework.afu.annotator.scanner;

import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.checkerframework.checker.formatter.qual.FormatMethod;
import org.checkerframework.checker.modifiability.qual.Growable;
import org.checkerframework.checker.modifiability.qual.IteratorPolyMod;
import org.checkerframework.checker.modifiability.qual.Modifiable;

/**
 * NewScanner scans the source tree and determines the index of a given new, where the i^th index
 * corresponds to the i^th new, using 0-based indexing.
 */
public final class NewScanner extends CommonScanner {
  /** If true, output diagnostic messages. */
  private static boolean debug = false;

  /**
   * A key for {@link #cache}: the arguments to {@link #indexOfNewTree}.
   *
   * @param path the path ending in {@code tree}
   * @param tree a new tree
   */
  private record PathAndTree(TreePath path, Tree tree) {}

  /** A cache of the results of {@link #indexOfNewTree}. */
  private static final @Modifiable Map<PathAndTree, Integer> cache = new HashMap<>();

  /**
   * Computes the index of the given new tree amongst all new trees inside its method, using 0-based
   * indexing. The tree has to be either a NewClassTree or a NewArrayTree. If the tree is not in a
   * method, then the index is computed
   *
   * @param origpath the path ending in the given new tree
   * @param tree the new tree to search for
   * @return the index of the given new tree
   */
  public static int indexOfNewTree(TreePath origpath, Tree tree) {
    if (debug) {
      debug("indexOfNewTree: %s%n", origpath.getLeaf());
    }

    PathAndTree args = new PathAndTree(origpath, tree);
    if (cache.containsKey(args)) {
      return cache.get(args);
    }

    TreePath path = TreePathUtil.findCountingContext(origpath);
    if (path == null) {
      return -1;
    }

    NewScanner lvts = new NewScanner(tree);
    lvts.scan(path, null);
    cache.put(args, lvts.index);

    return lvts.index;
  }

  private int index = -1;
  private boolean done = false;
  private final Tree tree;

  private NewScanner(Tree tree) {
    this.tree = tree;
  }

  @Override
  @SuppressWarnings("interning:not.interned") // reference equality check
  public Void visitNewClass(NewClassTree node, Void p) {
    if (!done) {
      index++;
    }
    if (tree == node) {
      done = true;
    }
    return super.visitNewClass(node, null);
  }

  @Override
  @SuppressWarnings("interning:not.interned") // reference equality check
  public Void visitNewArray(NewArrayTree node, Void p) {
    if (!done) {
      index++;
    }
    if (tree == node) {
      done = true;
    }
    return super.visitNewArray(node, null);
  }

  /**
   * Outputs debugging information, if debugging is enabled.
   *
   * @param fmt a format string
   * @param args the arguments to the format string
   */
  @FormatMethod
  public static void debug(String fmt, Object... args) {
    if (debug) {
      System.out.printf(fmt, args);
    }
  }

  /** For each method, all the locations where {@code new} instructions exist. */
  private static @Modifiable Map<String, @Growable @IteratorPolyMod List<Integer>>
      methodNameToNewOffsets = new HashMap<>();

  /**
   * Registers the location of a {@code new} instruction.
   *
   * @param methodName the name of the method that contains the {@code new} instruction
   * @param offset the offset of the {@code new} instruction
   */
  public static void addNewToMethod(String methodName, Integer offset) {
    if (debug) {
      debug("adding new to method: %s offset: %s%n", methodName, offset);
    }
    List<Integer> offsetList =
        methodNameToNewOffsets.computeIfAbsent(methodName, k -> new ArrayList<>());
    offsetList.add(offset);
  }

  public static Integer getMethodNewIndex(String methodName, Integer offset) {
    List<Integer> offsetList = methodNameToNewOffsets.get(methodName);
    if (offsetList == null) {
      throw new RuntimeException(
          "NewScanner.getMethodNewIndex() : " + "did not find offsets for method: " + methodName);
    }

    Integer offsetIndex = offsetList.indexOf(offset);
    if (offsetIndex < 0) {
      throw new RuntimeException(
          "NewScanner.getMethodNewIndex() : "
              + "in method: "
              + methodName
              + " did not find offset: "
              + offset);
    }

    return offsetIndex;
  }
}
