package com.example.briefdrop;

import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.StorageService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = FileConversionControllerTest.OWNER_EMAIL, roles = "USER")
class FileConversionControllerTest {

    static final String OWNER_EMAIL = "convert-owner@briefdrop.test";
    static final String OTHER_EMAIL = "convert-other@briefdrop.test";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TemplateRepository templateRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private UploadedFileRepository uploadedFileRepository;

    @Autowired
    private StorageService storageService;

    private Project project;
    private FormField fileField;

    @Autowired
    private com.example.briefdrop.repository.FileConversionJobRepository fileConversionJobRepository;

    @BeforeEach
    void seedData() {
        fileConversionJobRepository.deleteAll();
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();

        User owner = userRepository.save(new User(OWNER_EMAIL, "{noop}secret", "Convert Owner"));
        userRepository.save(new User(OTHER_EMAIL, "{noop}secret", "Other User"));

        Template template = new Template();
        template.setUser(owner);
        template.setName("Convert Checklist");
        template.setAdhoc(true);

        fileField = new FormField();
        fileField.setTemplate(template);
        fileField.setLabel("Source file");
        fileField.setFieldType("FILE");
        fileField.setRequired(true);
        fileField.setSortOrder(0);
        template.getFields().add(fileField);
        templateRepository.save(template);

        Project seeded = new Project();
        seeded.setUser(owner);
        seeded.setTemplate(template);
        seeded.setName("Convert Project");
        seeded.setStatus("IN_PROGRESS");
        seeded.setSlug("convert-project");
        project = projectRepository.save(seeded);
    }

    @AfterEach
    void cleanUp() {
        fileConversionJobRepository.deleteAll();
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();
    }

    private UploadedFile saveUpload(String filename, String contentType, byte[] bytes) throws Exception {
        MockMultipartFile multipart = new MockMultipartFile("file", filename, contentType, bytes);
        String key = storageService.store(multipart, filename);
        UploadedFile file = new UploadedFile();
        file.setProject(project);
        file.setFormField(fileField);
        file.setFilePath(key);
        file.setOriginalFilename(filename);
        file.setFileSize((long) bytes.length);
        file.setAiStatus("APPROVED");
        return uploadedFileRepository.save(file);
    }

    @Test
    void authorizedCsvToXlsxReturnsAttachmentWithValidBytes() throws Exception {
        byte[] csv = "name,amount\nAlice,10\nBob,20\n".getBytes(StandardCharsets.UTF_8);
        UploadedFile file = saveUpload("fiyat-listesi.csv", "text/csv", csv);

        MvcResult result = mockMvc.perform(post("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/convert")
                .param("targetFormat", "xlsx")
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"fiyat-listesi.xlsx\""))
            .andExpect(header().string("X-Converted-Filename", "fiyat-listesi.xlsx"))
            .andExpect(header().string("Content-Type", "application/octet-stream"))
            .andReturn();

        byte[] body = result.getResponse().getContentAsByteArray();
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(body))) {
            assertEquals("name", workbook.getSheetAt(0).getRow(0).getCell(0).getStringCellValue());
            assertEquals("Alice", workbook.getSheetAt(0).getRow(1).getCell(0).getStringCellValue());
        }
    }

    @Test
    void authorizedPngToPdfReturnsValidPdf() throws Exception {
        BufferedImage image = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        UploadedFile file = saveUpload("logo.png", "image/png", png.toByteArray());

        MvcResult result = mockMvc.perform(post("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/convert")
                .param("targetFormat", "pdf")
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"logo.pdf\""))
            .andReturn();

        byte[] body = result.getResponse().getContentAsByteArray();
        try (PDDocument document = Loader.loadPDF(body)) {
            assertEquals(1, document.getNumberOfPages());
        }
    }

    @Test
    @WithMockUser(username = OTHER_EMAIL, roles = "USER")
    void otherUsersFileReturns404InsteadOfConvertingOrLeaking() throws Exception {
        UploadedFile file = saveUpload(
            "data.csv", "text/csv", "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(post("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/convert")
                .param("targetFormat", "xlsx")
                .with(csrf()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void unsupportedTargetFormatReturns400JsonError() throws Exception {
        UploadedFile file = saveUpload(
            "data.csv", "text/csv", "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(post("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/convert")
                .param("targetFormat", "docx")
                .with(csrf()))
            .andExpect(status().isBadRequest())
            .andExpect(content().contentTypeCompatibleWith("application/json"))
            .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void fileNotBelongingToProjectReturns404() throws Exception {
        UploadedFile file = saveUpload(
            "data.csv", "text/csv", "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8));
        Project otherProject = new Project();
        otherProject.setUser(project.getUser());
        otherProject.setTemplate(project.getTemplate());
        otherProject.setName("Other Project");
        otherProject.setStatus("IN_PROGRESS");
        otherProject.setSlug("other-convert-project");
        otherProject = projectRepository.save(otherProject);

        mockMvc.perform(post("/app/projects/" + otherProject.getId()
                + "/files/" + file.getId() + "/convert")
                .param("targetFormat", "xlsx")
                .with(csrf()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void detailShowsConvertButtonOnlyForSupportedFiles() throws Exception {
        UploadedFile png = saveUpload("logo.png", "image/png", new byte[]{1, 2, 3});

        mockMvc.perform(get("/app/projects/" + project.getId()))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString(
                "data-bd-convert-open=\"bd-convert-modal-" + png.getId() + "\"")))
            .andExpect(content().string(containsString("id=\"bd-convert-modal-" + png.getId() + "\"")))
            .andExpect(content().string(containsString("Instant · Free")));

        png.setOriginalFilename("notes.txt");
        uploadedFileRepository.save(png);

        mockMvc.perform(get("/app/projects/" + project.getId()))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("notes.txt")))
            .andExpect(content().string(not(containsString("data-bd-convert-open=\"bd-convert-modal-"))))
            .andExpect(content().string(not(containsString("id=\"bd-convert-modal-"))));
    }

    @Test
    void missingTargetFormatReturns400() throws Exception {
        UploadedFile file = saveUpload(
            "data.csv", "text/csv", "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(post("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/convert")
                .with(csrf()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").exists());
    }
}
