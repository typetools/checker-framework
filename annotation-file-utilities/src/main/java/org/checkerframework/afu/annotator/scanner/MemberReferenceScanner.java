package org.checkerframework.afu.annotator.scanner;

import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.checkerframework.checker.modifiability.qual.Growable;
import org.checkerframework.checker.modifiability.qual.IteratorPolyMod;
import org.checkerframework.checker.modifiability.qual.Modifiable;

/**
 * MemberReferenceScanner stores information about the names and offsets of member references inside
 * a method, and can also be used to scan the source tree and determine the index of a given member
 * reference, where the i^th index corresponds to the i^th member reference, using 0-based indexing.
 */
public final class MemberReferenceScanner extends CommonScanner {

  /**
   * Computes the index of the given member reference amongst all member reference trees inside its
   * method, using 0-based indexing.
   *
   * @param origpath the path ending in the given member reference tree
   * @param tree the member reference tree to search for
   * @return the index of the given member reference tree
   */
  public static int indexOfMemberReferenceTree(TreePath origpath, Tree tree) {
    TreePath path = TreePathUtil.findCountingContext(origpath);
    if (path == null) {
      return -1;
    }

    MemberReferenceScanner mcs = new MemberReferenceScanner(tree);
    mcs.scan(path, null);
    return mcs.index;
  }

  private int index;
  private boolean done;
  private final Tree tree;

  /**
   * Creates a MemberReferenceScanner that will scan the source tree for the given node representing
   * the member reference to find.
   *
   * @param tree the given member reference to search for
   */
  private MemberReferenceScanner(Tree tree) {
    this.index = -1;
    this.done = false;
    this.tree = tree;
  }

  @Override
  @SuppressWarnings("interning:not.interned") // reference equality check
  public Void visitMemberReference(MemberReferenceTree node, Void p) {
    if (!done) {
      index++;
    }
    if (tree == node) {
      done = true;
    }
    return super.visitMemberReference(node, null);
  }

  /**
   * Maps the name of each method to the bytecode offsets of all member references in that method.
   */
  private static @Modifiable Map<String, @Growable @IteratorPolyMod List<Integer>>
      methodNameToMemberReferenceOffsets = new HashMap<>();

  /**
   * Adds a member reference bytecode offset to the current list of offsets for methodName. This
   * method must be called with monotonically increasing offsets for any one method.
   *
   * @param methodName the name of the method
   * @param offset the offset to add
   */
  public static void addMemberReferenceToMethod(String methodName, Integer offset) {
    List<Integer> offsetList =
        methodNameToMemberReferenceOffsets.computeIfAbsent(methodName, k -> new ArrayList<>());
    offsetList.add(offset);
  }

  /**
   * Returns the index of the given offset within the list of offsets for the given method, using
   * 0-based indexing, or returns a negative number if the offset is not one of the offsets in the
   * context.
   *
   * @param methodName the name of the method
   * @param offset the offset of the member reference
   * @return the index of the given offset, or a negative number if the offset does not exist inside
   *     the context
   */
  public static Integer getMemberReferenceIndex(String methodName, Integer offset) {
    List<Integer> offsetList = methodNameToMemberReferenceOffsets.get(methodName);
    if (offsetList == null) {
      return -1;
    }

    return offsetList.indexOf(offset);
  }
}
