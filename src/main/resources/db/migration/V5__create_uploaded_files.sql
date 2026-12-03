CREATE TABLE uploaded_files (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id),
    form_field_id BIGINT NOT NULL REFERENCES form_fields(id),
    file_path VARCHAR(500),
    text_value TEXT,
    file_size BIGINT,
    original_filename VARCHAR(300),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_uploaded_files_project ON uploaded_files(project_id);
 CREATE INDEX idx_uploaded_files_field ON uploaded_files(form_field_id);
