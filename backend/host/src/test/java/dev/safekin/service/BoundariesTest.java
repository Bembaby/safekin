package dev.safekin.service;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.stereotype.Repository;
import org.springframework.web.bind.annotation.RestController;

class BoundariesTest {
    @Test
    void httpControllersMustUseApplicationServicesForStorage() {
        var production =
                new ClassFileImporter()
                        .withImportOption(new ImportOption.DoNotIncludeTests())
                        .importPackagesOf(HostApplication.class);
        var controllers = noClasses().that().areAnnotatedWith(RestController.class);
        controllers
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "java.sql..",
                        "javax.sql..",
                        "org.springframework.jdbc..",
                        "jakarta.persistence..",
                        "org.hibernate..",
                        "org.springframework.data..")
                .check(production);
        controllers.should().dependOnClassesThat().areAnnotatedWith(Repository.class).check(production);
        controllers
                .should()
                .dependOnClassesThat()
                .areAssignableTo(org.springframework.data.repository.Repository.class)
                .check(production);
    }

    @Test
    void kernelAndSevenPackagesHaveNoHiddenShortcuts() {
        var modules = ApplicationModules.of(HostApplication.class);
        assertThat(modules.stream().map(m -> m.getIdentifier().toString()))
                .containsExactlyInAnyOrder(
                        "identity", "access", "history", "sharing", "audit", "sync", "dashboard");
        modules.verify();
    }
}
