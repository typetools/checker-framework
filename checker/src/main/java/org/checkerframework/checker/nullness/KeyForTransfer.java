package org.checkerframework.checker.nullness;

import com.sun.source.util.TreePath;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import org.checkerframework.checker.nullness.KeyForAnnotatedTypeFactory.KeyForDependentTypesHelper;
import org.checkerframework.checker.nullness.qual.KeyFor;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.flow.CFAbstractTransfer;
import org.checkerframework.framework.util.Contract;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.TreeUtils;

/**
 * KeyForTransfer ensures that java.util.Map.put and containsKey cause the appropriate @KeyFor
 * annotation to be added to the key.
 */
public class KeyForTransfer extends CFAbstractTransfer<KeyForValue, KeyForStore, KeyForTransfer> {

  /** The KeyFor.value element/field. */
  protected final ExecutableElement keyForValueElement;

  /**
   * Creates a new KeyForTransfer.
   *
   * @param analysis the analysis
   */
  public KeyForTransfer(KeyForAnalysis analysis) {
    super(analysis);

    ProcessingEnvironment processingEnv =
        ((KeyForAnnotatedTypeFactory) analysis.getTypeFactory()).getProcessingEnv();
    keyForValueElement = TreeUtils.getMethod(KeyFor.class, "value", 0, processingEnv);
  }

  /*
   * Provided that m is of a type that implements interface java.util.Map:
   * <ul>
   * <li>Given a call m.containsKey(k), ensures that k is @KeyFor("m") in the thenStore of the transfer result.
   * <li>Given a call m.put(k, ...), ensures that k is @KeyFor("m") in the thenStore and elseStore of the transfer result.
   * </ul>
   */
  @Override
  public TransferResult<KeyForValue, KeyForStore> visitMethodInvocation(
      MethodInvocationNode node, TransferInput<KeyForValue, KeyForStore> in) {

    TransferResult<KeyForValue, KeyForStore> result = super.visitMethodInvocation(node, in);
    KeyForAnnotatedTypeFactory factory = (KeyForAnnotatedTypeFactory) analysis.getTypeFactory();
    if (factory.isMapContainsKey(node) || factory.isMapPut(node)) {

      Node receiver = node.getTarget().getReceiver();
      // A call `super.containsKey(k)` makes `k` a key for the map that the caller calls `this`.
      JavaExpression receiverJe =
          KeyForAnnotatedTypeFactory.superMapToThis(JavaExpression.fromNode(receiver));
      String mapName = receiverJe.toString();
      JavaExpression keyExpr = JavaExpression.fromNode(node.getArgument(0));

      LinkedHashSet<String> keyForMaps = new LinkedHashSet<>();
      keyForMaps.add(mapName);

      KeyForValue previousKeyValue = in.getValueOfSubNode(node.getArgument(0));
      if (previousKeyValue != null) {
        for (AnnotationMirror prevAm : previousKeyValue.getAnnotations()) {
          if (prevAm != null && factory.areSameByClass(prevAm, KeyFor.class)) {
            keyForMaps.addAll(getKeys(prevAm));
          }
        }
      }

      AnnotationMirror am = factory.createKeyForAnnotationMirrorWithValue(keyForMaps);

      if (factory.isMapContainsKey(node)) {
        // method is Map.containsKey
        result.getThenStore().insertValue(keyExpr, am);
      } else {
        // method is Map.put
        result.getThenStore().insertValue(keyExpr, am);
        result.getElseStore().insertValue(keyExpr, am);
      }
    }

    return result;
  }

  /**
   * {@inheritDoc}
   *
   * <p>In the result, a map expression is an error expression, for which nothing is a key, if its
   * string representation would denote a different map at the invocation.
   */
  @Override
  protected AnnotationMirror viewpointAdaptPostconditionAnnotation(
      Contract postcondition, StringToJavaExpression stringToJavaExpr, Node invocationNode) {
    KeyForDependentTypesHelper helper =
        (KeyForDependentTypesHelper) analysis.getTypeFactory().getDependentTypesHelper();
    StringToJavaExpression mapToJavaExpr;
    if (invocationNode instanceof MethodInvocationNode methodInvocation) {
      mapToJavaExpr =
          helper.atInvocation(stringToJavaExpr, methodInvocation.getTreePath(), () -> {});
    } else if (invocationNode instanceof ObjectCreationNode objectCreation) {
      mapToJavaExpr = helper.atConstructorInvocation(objectCreation.getTree());
    } else {
      mapToJavaExpr = stringToJavaExpr;
    }
    // Do not call the overridden method.  It ignores the whole postcondition of a constructor if
    // any map expression refers to the new object, but the other map expressions are valid.
    return postcondition.viewpointAdaptDependentTypeAnnotation(
        analysis.getTypeFactory(), mapToJavaExpr, /* errorTree= */ null);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation removes each map that might name {@code variable}, and keeps the other
   * maps, both in the {@code @KeyFor} annotation and in the maps for which a value whose type is a
   * type variable is a key (see {@link KeyForValue#withoutMapsNaming}).
   */
  @Override
  protected KeyForValue valueNotNaming(
      KeyForValue value, @Nullable VariableElement variable, @Nullable TreePath path) {
    return value.withoutMapsNaming(variable, path);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation also returns true if {@code value} is a key for some map that need not
   * appear in an annotation (see {@link KeyForValue#getKeyForMaps}).
   */
  @Override
  protected boolean isInformative(KeyForValue value) {
    Set<String> keyForMaps = value.getKeyForMaps();
    return super.isInformative(value) || (keyForMaps != null && !keyForMaps.isEmpty());
  }

  /**
   * Returns the elements/arguments of a {@code @KeyFor} annotation.
   *
   * @param keyFor a {@code @KeyFor} annotation
   * @return the elements/arguments of a {@code @KeyFor} annotation
   */
  private Set<String> getKeys(AnnotationMirror keyFor) {
    if (keyFor.getElementValues().isEmpty()) {
      return Collections.emptySet();
    }

    return new LinkedHashSet<>(
        AnnotationUtils.getElementValueArray(keyFor, keyForValueElement, String.class));
  }
}
