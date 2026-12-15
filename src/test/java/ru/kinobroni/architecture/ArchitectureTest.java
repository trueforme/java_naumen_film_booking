package ru.kinobroni.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RestController;

@AnalyzeClasses(packages = "ru.kinobroni", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule LAYERS_MUST_POINT_INWARD =
            layeredArchitecture()
                    .consideringOnlyDependenciesInLayers()
                    .layer("Web")
                    .definedBy("..web..")
                    .layer("Service")
                    .definedBy("..service..")
                    .layer("Repository")
                    .definedBy("..repository..")
                    .layer("Domain")
                    .definedBy("..domain..")
                    .whereLayer("Web")
                    .mayNotBeAccessedByAnyLayer()
                    .whereLayer("Service")
                    .mayOnlyBeAccessedByLayers("Web")
                    .whereLayer("Repository")
                    .mayOnlyBeAccessedByLayers("Service")
                    .whereLayer("Domain")
                    .mayOnlyBeAccessedByLayers("Service", "Repository")
                    .because("dependencies must follow web -> service -> repository -> domain");

    @ArchTest
    static final ArchRule WEB_MUST_NOT_USE_DOMAIN_DIRECTLY =
            noClasses()
                    .that()
                    .resideInAPackage("ru.kinobroni.web..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("ru.kinobroni.domain..")
                    .because(
                            "the web layer must use service contracts instead of persistence entities");

    @ArchTest
    static final ArchRule TOP_LEVEL_PACKAGES_MUST_BE_FREE_OF_CYCLES =
            slices().matching("ru.kinobroni.(*)..")
                    .should()
                    .beFreeOfCycles()
                    .because("package cycles make layer boundaries unstable");

    @ArchTest
    static final ArchRule REPOSITORIES_MUST_BE_NAMED_AND_PLACED_CONSISTENTLY =
            classes()
                    .that()
                    .resideInAPackage("..repository..")
                    .and()
                    .doNotHaveSimpleName("package-info")
                    .should()
                    .beInterfaces()
                    .andShould()
                    .haveSimpleNameEndingWith("Repository");

    @ArchTest
    static final ArchRule SERVICES_MUST_BE_NAMED_AND_PLACED_CONSISTENTLY =
            classes()
                    .that()
                    .areAnnotatedWith(Service.class)
                    .should()
                    .resideInAPackage("..service..")
                    .andShould()
                    .haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule MVC_CONTROLLERS_MUST_BE_NAMED_AND_PLACED_CONSISTENTLY =
            classes()
                    .that()
                    .areAnnotatedWith(Controller.class)
                    .should()
                    .resideInAPackage("..web..")
                    .andShould()
                    .haveSimpleNameEndingWith("Controller");

    @ArchTest
    static final ArchRule REST_CONTROLLERS_MUST_BE_NAMED_AND_PLACED_CONSISTENTLY =
            classes()
                    .that()
                    .areAnnotatedWith(RestController.class)
                    .should()
                    .resideInAPackage("..web..")
                    .andShould()
                    .haveSimpleNameEndingWith("Controller");

    @ArchTest
    static final ArchRule FIELD_INJECTION_IS_FORBIDDEN =
            noFields()
                    .should()
                    .beAnnotatedWith(Autowired.class)
                    .because("constructor injection makes dependencies explicit and testable");
}
