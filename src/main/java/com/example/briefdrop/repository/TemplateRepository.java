package com.example.briefdrop.repository;

import com.example.briefdrop.entity.Template;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TemplateRepository extends JpaRepository<Template, Long> {

    List<Template> findByUserIsNull();

    List<Template> findByUserId(Long userId);

    List<Template> findByUserIdOrUserIsNull(Long userId);
}
