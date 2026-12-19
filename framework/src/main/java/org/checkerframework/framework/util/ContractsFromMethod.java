package org.checkerframework.framework.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Name;
import javax.lang.model.util.ElementFilter;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.ConditionalPostconditionAnnotation;
import org.checkerframework.framework.qual.EnsuresQualifier;
import org.checkerframework.framework.qual.EnsuresQualifierIf;
import org.checkerframework.framework.qual.PostconditionAnnotation;
import org.checkerframework.framework.qual.PreconditionAnnotation;
import org.checkerframework.framework.qual.QualifierArgument;
import org.checkerframework.framework.qual.RequiresQualifier;
import org.checkerframework.framework.type.AnnotatedTypeFactory.AnnotationWithMetaAnnotation;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.TreeUtils;

/**
 * A utility class to retrieve pre- and postconditions from a method.
 *
 * @see PreconditionAnnotation
 * @see RequiresQualifier
 * @see PostconditionAnnotation
 * @see EnsuresQualifier
 * @see ConditionalPostconditionAnnotation
 * @see EnsuresQualifierIf
 */
// TODO: This class assumes that most annotations have a field named "expression". If not, issue a
// more helpful error message.
public class ContractsFromMethod {

  /** The QualifierArgument.value field/element. */
  protected final ExecutableElement qualifierArgumentValueElement;

  /** The factory that this ContractsFromMethod is associated with. */
  protected final GenericAnnotatedTypeFactory<?, ?, ?, ?> factory;

  /**
   * Creates a ContractsFromMethod for the given factory.
   *
   * @param factory the type factory associated with the newly-created ContractsFromMethod
   */
  public ContractsFromMethod(GenericAnnotatedTypeFactory<?, ?, ?, ?> factory) {
    this.factory = factory;
    qualifierArgumentValueElement =
        TreeUtils.getMethod(QualifierArgument.class, "value", 0, factory.getProcessingEnv());
  }

  /**
   * Returns all the contracts on method or constructor {@code executableElement}.
   *
   * @param executableElement the method or constructor whose contracts to retrieve
   * @return the contracts on {@code executableElement}
   */
  public Set<Contract> getContracts(ExecutableElement executableElement) {
    Set<Contract> contracts = new LinkedHashSet<>();
    // TODO: It is inefficient to call getContractsOfKind three times.
    contracts.addAll(getPreconditions(executableElement));
    contracts.addAll(getPostconditions(executableElement));
    contracts.addAll(getConditionalPostconditions(executableElement));
    return contracts;
  }

  /**
   * Returns the precondition contracts on method or constructor {@code executableElement}.
   *
   * @param executableElement the method whose contracts to return
   * @return the precondition contracts on {@code executableElement}
   */
  public Set<Contract.Precondition> getPreconditions(ExecutableElement executableElement) {
    return getContractsOfKind(
        executableElement, Contract.Kind.PRECONDITION, Contract.Precondition.class);
  }

  /**
   * Returns the postcondition contracts on {@code executableElement}.
   *
   * @param executableElement the method whose contracts to return
   * @return the postcondition contracts on {@code executableElement}
   */
  public Set<Contract.Postcondition> getPostconditions(ExecutableElement executableElement) {
    return getContractsOfKind(
        executableElement, Contract.Kind.POSTCONDITION, Contract.Postcondition.class);
  }

  /**
   * Returns the conditional postcondition contracts on method {@code methodElement}.
   *
   * @param methodElement the method whose contracts to return
   * @return the conditional postcondition contracts on {@code methodElement}
   */
  public Set<Contract.ConditionalPostcondition> getConditionalPostconditions(
      ExecutableElement methodElement) {
    return getContractsOfKind(
        methodElement,
        Contract.Kind.CONDITIONALPOSTCONDITION,
        Contract.ConditionalPostcondition.class);
  }

  // Helper methods

  /**
   * Returns the contracts (of a particular kind) on method or constructor {@code
   * executableElement}.
   *
   * @param <T> the type of {@link Contract} to return
   * @param executableElement the method whose contracts to return
   * @param kind the kind of contracts to retrieve
   * @param clazz the class to determine the return type
   * @return the contracts on {@code executableElement}
   */
  private <T extends Contract> Set<T> getContractsOfKind(
      ExecutableElement executableElement, Contract.Kind kind, Class<T> clazz) {
    Set<T> result = new LinkedHashSet<>();
    // Check for a single framework-defined contract annotation.
    // The result is RequiresQualifier, EnsuresQualifier, EnsuresQualifierIf, or null.
    AnnotationMirror frameworkContractAnno =
        factory.getDeclAnnotation(executableElement, kind.frameworkContractClass);
    if (frameworkContractAnno != null) {
      result.addAll(getContract(kind, frameworkContractAnno, clazz));
    }

    // Check for a framework-defined wrapper around contract annotations.
    // The result is RequiresQualifier.List, EnsuresQualifier.List, or EnsuresQualifierIf.List.
    // Add its elements to `result`.
    AnnotationMirror frameworkContractListAnno =
        factory.getDeclAnnotation(executableElement, kind.frameworkContractListClass);
    if (frameworkContractListAnno != null) {
      List<AnnotationMirror> frameworkContractAnnoList =
          factory.getContractListValues(frameworkContractListAnno);
      for (AnnotationMirror a : frameworkContractAnnoList) {
        result.addAll(getContract(kind, a, clazz));
      }
    }

    // Check for type-system specific annotations.  These are the annotations that are
    // meta-annotated by `kind.metaAnnotation`, which is PreconditionAnnotation,
    // PostconditionAnnotation, or ConditionalPostconditionAnnotation.
    List<AnnotationWithMetaAnnotation> declAnnotations =
        factory.getDeclAnnotationWithMetaAnnotation(executableElement, kind.metaAnnotation);
    for (AnnotationWithMetaAnnotation r : declAnnotations) {
      AnnotationMirror anno = r.annotation();
      // contractAnno is the meta-annotation on anno, such as PreconditionAnnotation,
      // PostconditionAnnotation, or ConditionalPostconditionAnnotation.
      AnnotationMirror contractAnno = r.metaAnnotation();
      AnnotationMirror enforcedQualifier =
          getQualifierEnforcedByContractAnnotation(contractAnno, anno);
      if (enforcedQualifier == null) {
        continue;
      }
      List<String> expressions = factory.getContractExpressions(kind, anno);
      Collections.sort(expressions);
      Boolean ensuresQualifierIfResult = factory.getEnsuresQualifierIfResult(kind, anno);

      for (String expr : expressions) {
        T contract =
            clazz.cast(
                Contract.create(kind, expr, enforcedQualifier, anno, ensuresQualifierIfResult));
        result.add(contract);
      }
    }
    return result;
  }

  /**
   * A contract annotation as written in source code, together with a qualifier that it enforces.
   * Unlike a {@link Contract}, it is not specific to any expression.
   *
   * @param contractAnnotation a contract annotation as written, such as
   *     {@code @RequiresQualifier(expression = "f", qualifier = Odd.class)} or
   *     {@code @RequiresNonNull("f")}
   * @param qualifier a qualifier that {@code contractAnnotation} enforces
   */
  public record WrittenContract(AnnotationMirror contractAnnotation, AnnotationMirror qualifier) {}

  /**
   * Returns the contract annotations that are written on method or constructor {@code
   * executableElement}, each with a qualifier that it enforces. The result has an entry for each
   * written contract annotation (and for each contract meta-annotation on it), regardless of how
   * many expressions the annotation names, even none. Elements of wrappers for repeated framework
   * contract annotations, such as {@code @RequiresQualifier.List}, are included. Contract
   * annotations whose qualifier could not be determined are omitted.
   *
   * <p>Unlike {@link #getContracts}, this does not expand a contract annotation into one contract
   * per expression. This is useful for issuing a diagnostic at each written contract annotation.
   *
   * @param executableElement the method or constructor whose contract annotations to examine
   * @return the contract annotations that are written on {@code executableElement}, each with a
   *     qualifier that it enforces
   */
  public List<WrittenContract> getWrittenContracts(ExecutableElement executableElement) {
    List<WrittenContract> result = new ArrayList<>();
    for (Contract.Kind kind : Contract.Kind.values()) {
      // A framework-defined contract annotation: RequiresQualifier, EnsuresQualifier, or
      // EnsuresQualifierIf.
      AnnotationMirror frameworkContractAnno =
          factory.getDeclAnnotation(executableElement, kind.frameworkContractClass);
      if (frameworkContractAnno != null) {
        addWrittenContract(
            result,
            frameworkContractAnno,
            getQualifierEnforcedByContractAnnotation(frameworkContractAnno));
      }

      // A framework-defined wrapper around contract annotations: RequiresQualifier.List,
      // EnsuresQualifier.List, or EnsuresQualifierIf.List.
      AnnotationMirror frameworkContractListAnno =
          factory.getDeclAnnotation(executableElement, kind.frameworkContractListClass);
      if (frameworkContractListAnno != null) {
        for (AnnotationMirror a : factory.getContractListValues(frameworkContractListAnno)) {
          addWrittenContract(result, a, getQualifierEnforcedByContractAnnotation(a));
        }
      }

      // Type-system-specific contract annotations, which are meta-annotated by
      // PreconditionAnnotation, PostconditionAnnotation, or ConditionalPostconditionAnnotation.
      for (AnnotationWithMetaAnnotation r :
          factory.getDeclAnnotationWithMetaAnnotation(executableElement, kind.metaAnnotation)) {
        AnnotationMirror anno = r.annotation();
        addWrittenContract(
            result, anno, getQualifierEnforcedByContractAnnotation(r.metaAnnotation(), anno));
      }
    }
    return result;
  }

  /**
   * Adds a {@link WrittenContract} to {@code result}, if {@code qualifier} is non-null.
   *
   * @param result the list to side-effect
   * @param contractAnnotation a contract annotation as written
   * @param qualifier the qualifier that {@code contractAnnotation} enforces, or null if it could
   *     not be determined
   */
  private static void addWrittenContract(
      List<WrittenContract> result,
      AnnotationMirror contractAnnotation,
      @Nullable AnnotationMirror qualifier) {
    if (qualifier != null) {
      result.add(new WrittenContract(contractAnnotation, qualifier));
    }
  }

  /**
   * Returns the contracts expressed by the given framework contract annotation.
   *
   * @param <T> the type of {@link Contract} to return
   * @param kind the kind of {@code contractAnnotation}
   * @param contractAnnotation a {@link RequiresQualifier}, {@link EnsuresQualifier}, or {@link
   *     EnsuresQualifierIf}
   * @param clazz the class to determine the return type
   * @return the contracts expressed by the given annotation, or the empty set if the argument is
   *     null
   */
  private <T extends Contract> Set<T> getContract(
      Contract.Kind kind, AnnotationMirror contractAnnotation, Class<T> clazz) {
    if (contractAnnotation == null) {
      return Collections.emptySet();
    }

    AnnotationMirror enforcedQualifier =
        getQualifierEnforcedByContractAnnotation(contractAnnotation);
    if (enforcedQualifier == null) {
      return Collections.emptySet();
    }

    List<String> expressions = factory.getContractExpressions(contractAnnotation);
    Collections.sort(expressions);

    Boolean ensuresQualifierIfResult =
        factory.getEnsuresQualifierIfResult(kind, contractAnnotation);

    Set<T> result = new LinkedHashSet<>();
    for (String expr : expressions) {
      T contract =
          clazz.cast(
              Contract.create(
                  kind, expr, enforcedQualifier, contractAnnotation, ensuresQualifierIfResult));
      result.add(contract);
    }
    return result;
  }

  /**
   * Returns the annotation mirror as specified by the {@code qualifier} element in {@code
   * contractAnno}.
   *
   * @param contractAnno a pre- or post-condition annotation, such as {@code @RequiresQualifier}
   * @return the type annotation specified in {@code contractAnno.qualifier}, or null if the
   *     qualifier could not be loaded or is not a supported qualifier of the type system
   */
  private @Nullable AnnotationMirror getQualifierEnforcedByContractAnnotation(
      AnnotationMirror contractAnno) {
    return getQualifierEnforcedByContractAnnotation(contractAnno, null, null);
  }

  /**
   * Returns the annotation mirror as specified by the {@code qualifier} element in {@code
   * contractAnno}, with elements/arguments taken from {@code argumentAnno}.
   *
   * @param contractAnno a contract meta-annotation, such as {@code @PreconditionAnnotation}
   * @param argumentAnno a contract annotation that is meta-annotated by {@code contractAnno}; it
   *     supplies the elements/fields in the return value
   * @return the type annotation specified in {@code contractAnno.qualifier}, or null if the
   *     qualifier could not be loaded or is not a supported qualifier of the type system
   */
  private @Nullable AnnotationMirror getQualifierEnforcedByContractAnnotation(
      AnnotationMirror contractAnno, AnnotationMirror argumentAnno) {

    Map<String, String> argumentRenaming =
        makeArgumentRenaming(argumentAnno.getAnnotationType().asElement());
    return getQualifierEnforcedByContractAnnotation(contractAnno, argumentAnno, argumentRenaming);
  }

  /**
   * Returns the annotation mirror as specified by the "qualifier" element in {@code contractAnno}.
   * If {@code argumentAnno} is specified, then elements/arguments are copied from {@code
   * argumentAnno} to the returned annotation, renamed according to {@code argumentRenaming}. If
   * {@code argumentAnno} is not specified, the result has no elements/arguments; this might make it
   * invalid.
   *
   * <p>This is a helper method. Use one of its overloads if possible.
   *
   * @param contractAnno a contract annotation, such as {@code @RequiresQualifier}, which has a
   *     {@code qualifier} element/field
   * @param argumentAnno annotation containing the element {@code values}, or {@code null}
   * @param argumentRenaming renaming of argument names, which maps from names in {@code
   *     argumentAnno} to names used in the returned annotation, or {@code null}
   * @return a qualifier whose type is that of {@code contractAnno.qualifier}, or an alias for it,
   *     or null if the qualifier could not be loaded or is not a supported qualifier of the type
   *     system
   */
  private @Nullable AnnotationMirror getQualifierEnforcedByContractAnnotation(
      AnnotationMirror contractAnno,
      @Nullable AnnotationMirror argumentAnno,
      @Nullable Map<String, String> argumentRenaming) {

    @SuppressWarnings("deprecation") // permitted for use in the framework
    Name c = AnnotationUtils.getElementValueClassName(contractAnno, "qualifier", false);

    AnnotationMirror anno;
    if (argumentAnno == null || argumentRenaming.isEmpty()) {
      // If there are no arguments, use factory method that allows caching
      anno = AnnotationBuilder.fromName(factory.getElementUtils(), c);
    } else {
      AnnotationBuilder builder = new AnnotationBuilder(factory.getProcessingEnv(), c);
      builder.copyRenameElementValuesFromAnnotation(argumentAnno, argumentRenaming);
      anno = builder.build();
    }

    if (anno == null) {
      // The annotation class could not be loaded.
      return null;
    }

    anno = factory.canonicalAnnotation(anno);
    if (factory.isSupportedQualifier(anno)) {
      return anno;
    } else {
      return null;
    }
  }

  /**
   * Makes a map from element names of a contract annotation to qualifier argument names, as defined
   * by {@link QualifierArgument}.
   *
   * <p>Each element of {@code contractAnnoElement} that is annotated by {@link QualifierArgument}
   * is mapped to the name specified by the value of {@link QualifierArgument}. If the value is not
   * specified or is an empty string, then the element is mapped to an argument of the same name.
   *
   * @param contractAnnoElement the declaration of the contract annotation containing the elements
   * @return map from the names of elements of {@code contractAnnoElement} to the corresponding
   *     qualifier argument names
   * @see QualifierArgument
   */
  private Map<String, String> makeArgumentRenaming(Element contractAnnoElement) {
    HashMap<String, String> argumentRenaming = new HashMap<>();
    for (ExecutableElement meth :
        ElementFilter.methodsIn(contractAnnoElement.getEnclosedElements())) {
      AnnotationMirror argumentAnnotation =
          factory.getDeclAnnotation(meth, QualifierArgument.class);
      if (argumentAnnotation != null) {
        String sourceName = meth.getSimpleName().toString();
        String targetName =
            AnnotationUtils.getElementValue(
                argumentAnnotation, qualifierArgumentValueElement, String.class);
        if (targetName == null || targetName.isEmpty()) {
          targetName = sourceName;
        }
        argumentRenaming.put(sourceName, targetName);
      }
    }
    return argumentRenaming;
  }
}
