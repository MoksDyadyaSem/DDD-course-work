package ru.fastfood.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest
@AutoConfigureMockMvc
@Import(SecFetchSiteFilterTest.ProbeController.class)
class SecFetchSiteFilterTest {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void postWithoutSecFetchSiteIsAllowed() throws Exception {
		mockMvc.perform(post("/__scaffold/probe").contentType(MediaType.TEXT_PLAIN).content("x"))
				.andExpect(status().isOk())
				.andExpect(content().string("ok"));
	}

	@Test
	void postSameOriginIsAllowed() throws Exception {
		mockMvc.perform(post("/__scaffold/probe").header("Sec-Fetch-Site", "same-origin"))
				.andExpect(status().isOk());
	}

	@Test
	void postNoneIsAllowed() throws Exception {
		mockMvc.perform(post("/__scaffold/probe").header("Sec-Fetch-Site", "none"))
				.andExpect(status().isOk());
	}

	@Test
	void postCrossSiteIsForbidden() throws Exception {
		mockMvc.perform(post("/__scaffold/probe").header("Sec-Fetch-Site", "cross-site"))
				.andExpect(status().isForbidden());
	}

	@Test
	void putSameSiteIsForbidden() throws Exception {
		mockMvc.perform(put("/__scaffold/probe").header("Sec-Fetch-Site", "same-site"))
				.andExpect(status().isForbidden());
	}

	@Test
	void patchCrossSiteIsForbidden() throws Exception {
		mockMvc.perform(patch("/__scaffold/probe").header("Sec-Fetch-Site", "cross-site"))
				.andExpect(status().isForbidden());
	}

	@Test
	void deleteCrossSiteIsForbidden() throws Exception {
		mockMvc.perform(delete("/__scaffold/probe").header("Sec-Fetch-Site", "cross-site"))
				.andExpect(status().isForbidden());
	}

	@Test
	void getCrossSiteIsAllowed() throws Exception {
		mockMvc.perform(get("/__scaffold/probe").header("Sec-Fetch-Site", "cross-site"))
				.andExpect(status().isOk());
	}

	@RestController
	static class ProbeController {

		@GetMapping("/__scaffold/probe")
		String get() {
			return "ok";
		}

		@PostMapping("/__scaffold/probe")
		String post() {
			return "ok";
		}

		@PutMapping("/__scaffold/probe")
		String put() {
			return "ok";
		}

		@PatchMapping("/__scaffold/probe")
		String patch() {
			return "ok";
		}

		@DeleteMapping("/__scaffold/probe")
		String delete() {
			return "ok";
		}

	}

}
