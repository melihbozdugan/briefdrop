package com.example.briefdrop.repository;

import com.example.briefdrop.entity.FormField;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface FormFieldRepository extends JpaRepository<FormField, Long> {

    @Query("SELECT f.template.id, COUNT(f) FROM FormField f WHERE f.template.id IN :templateIds GROUP BY f.template.id")
    List<Object[]> countByTemplateIds(@Param("templateIds") Collection<Long> templateIds);
}
