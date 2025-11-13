package com.company.baseline.util;

import org.apache.maven.model.Dependency;
import org.apache.maven.model.DependencyManagement;
import org.apache.maven.model.Model;
import org.apache.maven.model.building.DefaultModelBuilderFactory;
import org.apache.maven.model.building.DefaultModelBuildingRequest;
import org.apache.maven.model.building.ModelBuilder;
import org.apache.maven.model.building.ModelBuildingRequest;
import org.apache.maven.model.building.ModelBuildingResult;
import org.apache.maven.model.resolution.ModelResolver;
import org.apache.maven.model.resolution.UnresolvableModelException;
import org.apache.maven.model.io.DefaultModelReader;
import org.apache.maven.model.io.ModelReader;
import org.apache.maven.model.building.ModelSource;
import org.apache.maven.model.Parent;
import org.apache.maven.model.Repository;
import org.apache.maven.model.RepositoryPolicy;
import org.apache.maven.model.building.FileModelSource;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.connector.basic.BasicRepositoryConnectorFactory;
import org.eclipse.aether.repository.LocalRepository;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.repository.RemoteRepository.Builder;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.spi.connector.RepositoryConnectorFactory;
import org.eclipse.aether.spi.connector.transport.TransporterFactory;
import org.eclipse.aether.transport.file.FileTransporterFactory;
import org.eclipse.aether.transport.http.HttpTransporterFactory;
import org.eclipse.aether.util.repository.AuthenticationBuilder;
import org.apache.maven.repository.internal.MavenRepositorySystemUtils;
import org.codehaus.plexus.DefaultPlexusContainer;
import org.codehaus.plexus.PlexusContainer;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public class MavenModelService {
    public List<Map<String, String>> resolveDependencies(File pomFile, File localRepoDir) {
        RepositorySystem system = newRepositorySystem();
        RepositorySystemSession session = newSession(system, localRepoDir);
        List<RemoteRepository> remotes = defaultRemotes();
        ModelBuilder builder = new DefaultModelBuilderFactory().newInstance();
        DefaultModelBuildingRequest request = new DefaultModelBuildingRequest();
        request.setModelSource(new FileModelSource(pomFile));
        request.setValidationLevel(ModelBuildingRequest.VALIDATION_LEVEL_MINIMAL);
        request.setTwoPhaseBuilding(false);
        request.setSystemProperties(System.getProperties());
        request.setModelResolver(new AetherModelResolver(system, session, remotes));
        ModelBuildingResult result;
        try {
            result = builder.build(request);
        } catch (Exception e) {
            return new ArrayList<>();
        }
        Model model = result.getEffectiveModel();
        Map<String, String> dm = new HashMap<>();
        DependencyManagement dependencyManagement = model.getDependencyManagement();
        if (dependencyManagement != null && dependencyManagement.getDependencies() != null) {
            for (Dependency d : dependencyManagement.getDependencies()) {
                String g = d.getGroupId();
                String a = d.getArtifactId();
                String v = d.getVersion();
                if (g != null && a != null && v != null) {
                    dm.put(g + ":" + a, v);
                }
            }
        }
        List<Map<String, String>> out = new ArrayList<>();
        List<Dependency> deps = model.getDependencies();
        if (deps != null) {
            for (Dependency d : deps) {
                String g = d.getGroupId();
                String a = d.getArtifactId();
                String v = d.getVersion();
                if ((v == null || v.isBlank()) && g != null && a != null) {
                    String key = g + ":" + a;
                    String mv = dm.get(key);
                    if (mv != null && !mv.isBlank()) {
                        v = mv;
                    }
                }
                out.add(Map.of(
                        "groupId", Objects.toString(g, ""),
                        "artifactId", Objects.toString(a, ""),
                        "version", (v == null || v.isBlank()) ? "unknown" : v
                ));
            }
        }
        return out;
    }

    private RepositorySystem newRepositorySystem() {
        org.eclipse.aether.impl.DefaultServiceLocator locator = MavenRepositorySystemUtils.newServiceLocator();
        locator.addService(RepositoryConnectorFactory.class, BasicRepositoryConnectorFactory.class);
        locator.addService(TransporterFactory.class, FileTransporterFactory.class);
        locator.addService(TransporterFactory.class, HttpTransporterFactory.class);
        return locator.getService(RepositorySystem.class);
    }

    private RepositorySystemSession newSession(RepositorySystem system, File localRepoDir) {
        org.eclipse.aether.DefaultRepositorySystemSession session = MavenRepositorySystemUtils.newSession();
        LocalRepository localRepo = new LocalRepository(localRepoDir);
        session.setLocalRepositoryManager(system.newLocalRepositoryManager(session, localRepo));
        return session;
    }

    private List<RemoteRepository> defaultRemotes() {
        List<RemoteRepository> remotes = new ArrayList<>();
        remotes.add(new Builder("central", "default", "https://repo.maven.apache.org/maven2").build());
        return remotes;
    }

    static class AetherModelResolver implements ModelResolver {
        private final RepositorySystem system;
        private final RepositorySystemSession session;
        private final List<RemoteRepository> repositories;

        AetherModelResolver(RepositorySystem system, RepositorySystemSession session, List<RemoteRepository> repositories) {
            this.system = system;
            this.session = session;
            this.repositories = new ArrayList<>(repositories);
        }

        @Override
        public ModelSource resolveModel(String groupId, String artifactId, String version) throws UnresolvableModelException {
            try {
                Artifact artifact = new DefaultArtifact(groupId, artifactId, "pom", version);
                ArtifactRequest request = new ArtifactRequest(artifact, repositories, null);
                ArtifactResult result = system.resolveArtifact(session, request);
                File file = result.getArtifact().getFile();
                return new FileModelSource(file);
            } catch (Exception e) {
                throw new UnresolvableModelException(e.getMessage(), groupId, artifactId, version, e);
            }
        }

        @Override
        public ModelSource resolveModel(Parent parent) throws UnresolvableModelException {
            return resolveModel(parent.getGroupId(), parent.getArtifactId(), parent.getVersion());
        }

        @Override
        public ModelSource resolveModel(org.apache.maven.model.Dependency dependency) throws UnresolvableModelException {
            return resolveModel(dependency.getGroupId(), dependency.getArtifactId(), dependency.getVersion());
        }

        @Override
        public void addRepository(org.apache.maven.model.Repository repository) throws org.apache.maven.model.resolution.InvalidRepositoryException {}

        @Override
        public void addRepository(org.apache.maven.model.Repository repository, boolean replace) throws org.apache.maven.model.resolution.InvalidRepositoryException {}

        @Override
        public ModelResolver newCopy() {
            return new AetherModelResolver(system, session, repositories);
        }
    }
}
