package org.checkerframework.framework.type.poly;

import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import javax.lang.model.element.VariableElement;
import org.checkerframework.framework.qual.PolymorphicQualifier;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;

/**
 * Interface to implement qualifier polymorphism.
 *
 * @see PolymorphicQualifier
 * @see AbstractQualifierPolymorphism
 * @see DefaultQualifierPolymorphism
 */
public interface QualifierPolymorphism {

  /**
   * Returns true if {@code type} has any polymorphic qualifiers.
   *
   * @param type a type that might have polymorphic qualifiers
   * @return true if {@code type} has any polymorphic qualifiers
   */
  boolean hasPolymorphicQualifiers(AnnotatedTypeMirror type);

  /**
   * Resolves polymorphism annotations for the given type.
   *
   * @param tree the tree associated with the type
   * @param type the type to annotate; is side-effected by this method
   */
  void resolve(MethodInvocationTree tree, AnnotatedExecutableType type);

  /**
   * Resolves polymorphism annotations for the given type.
   *
   * @param tree the tree associated with the type
   * @param type the type to annotate; is side-effected by this method
   */
  void resolve(NewClassTree tree, AnnotatedExecutableType type);

  /**
   * Resolves the polymorphic qualifiers in {@code memberReference}, the type of the method that
   * {@code tree} refers to, by side-effecting it.
   *
   * @param tree a member reference
   * @param functionalInterface the type of the functional interface method that {@code tree}
   *     implements
   * @param memberReference the type of the method that {@code tree} refers to; is side-effected by
   *     this method
   */
  void resolve(
      MemberReferenceTree tree,
      AnnotatedExecutableType functionalInterface,
      AnnotatedExecutableType memberReference);

  /**
   * Resolves polymorphism annotations for the given field type.
   *
   * @param field the field element whose poly annotation must be resolved
   * @param owner the type of the object whose field is being typed
   * @param type type of the field which still has poly annotations
   */
  void resolve(VariableElement field, AnnotatedTypeMirror owner, AnnotatedTypeMirror type);
}
