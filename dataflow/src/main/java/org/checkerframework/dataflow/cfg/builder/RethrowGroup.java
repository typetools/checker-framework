package org.checkerframework.dataflow.cfg.builder;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.modifiability.qual.Modifiable;
import org.plumelib.util.ArrayMap;

/**
 * A set of exception types that share one exceptional finally-block copy.
 *
 * <p>An exceptional finally-block copy is a copy of an original finally block. It runs when an
 * exception reaches the original finally block (as defined in the documentation of {@link
 * TryFinallyFrame}), and it rethrows the exception after the finally-block copy completes normally.
 * The types in a group, such as {@code java.io.IOException} and {@code java.lang.RuntimeException},
 * are some of the types of the exceptions that reach the original finally block.
 *
 * <p>For each type in a group, the group stores the type's copy-entry label: the label that the
 * original finally block's {@link TryFinallyFrame} designates as the destination of exceptions of
 * the type. The types in a group have different copy-entry labels, but all of them label one
 * location in the CFG: the first node of the group's finally-block copy, where control enters the
 * finally-block copy. The labels differ because the {@link TryFinallyFrame} creates one label for
 * each type (see {@link TryFinallyFrame#getExceptionLabels}), before the CFG builder groups the
 * types. When some node throws an exception that reaches the original finally block, control flows
 * in the CFG along an exceptional edge from that node to the copy-entry label. The group stores
 * references to the labels that the {@link TryFinallyFrame} creates.
 */
/*package-private*/ final class RethrowGroup {

  /**
   * For each type in this group, its copy-entry label. Like the map in {@link TryFinallyFrame}, it
   * maps few types. Every {@code Label} value labels the same location in the CFG: the first node
   * of the group's finally-block copy.
   */
  private final @Modifiable Map<TypeMirror, Label> copyEntryLabels = new ArrayMap<>();

  /** Creates an empty RethrowGroup. */
  /*package-private*/ RethrowGroup() {}

  /**
   * Adds the given type and label to this group.
   *
   * @param type a type of exception that reaches the original finally block and is not in this
   *     group
   * @param copyEntryLabel the copy-entry label of {@code type}: the label that the original finally
   *     block's {@link TryFinallyFrame} designates as the destination of exceptions of type {@code
   *     type} (see {@link TryFinallyFrame#getExceptionLabels})
   */
  /*package-private*/ void add(TypeMirror type, Label copyEntryLabel) {
    copyEntryLabels.put(type, copyEntryLabel);
  }

  /**
   * Returns the types in this group.
   *
   * @return the types in this group, in a deterministic order
   */
  /*package-private*/ Set<TypeMirror> types() {
    return Collections.unmodifiableSet(copyEntryLabels.keySet());
  }

  /**
   * Returns the copy-entry labels of the types in this group.
   *
   * @return the copy-entry labels of the types in this group, in the same order as {@link #types}
   */
  /*package-private*/ Collection<Label> copyEntryLabels() {
    return Collections.unmodifiableCollection(copyEntryLabels.values());
  }

  /**
   * Returns a new group that contains every type in the given groups.
   *
   * @param groups a list of groups for the same finally block; no type is in more than one of the
   *     groups
   * @return a new group that contains every type in {@code groups}, in a deterministic order
   */
  /*package-private*/ static RethrowGroup merge(List<RethrowGroup> groups) {
    RethrowGroup result = new RethrowGroup();
    for (RethrowGroup group : groups) {
      result.copyEntryLabels.putAll(group.copyEntryLabels);
    }
    return result;
  }

  @Override
  public String toString() {
    return "RethrowGroup" + copyEntryLabels;
  }
}
