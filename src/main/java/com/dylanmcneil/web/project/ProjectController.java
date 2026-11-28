package com.dylanmcneil.web.project;

import com.dylanmcneil.web.project.ProjectService.Project;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class ProjectController {

	private final ProjectService projects;

	public ProjectController(ProjectService projects) {
		this.projects = projects;
	}

	/** Public: the home page's projects list. */
	@GetMapping("/api/projects")
	public List<Project> list() {
		return projects.projects();
	}
}
