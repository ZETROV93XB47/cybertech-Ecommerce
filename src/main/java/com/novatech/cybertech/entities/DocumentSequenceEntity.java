package com.novatech.cybertech.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Counter of one numbering series for one year ({@code FA-2026}): the next number to give.
 *
 * <p>Deliberately not a {@link BaseEntity}: a counter row has no business identity, no audit
 * dates and no optimistic version. It is only ever read under a pessimistic lock
 * ({@code DocumentSequenceRepository#lockByKey}) in the transaction that writes the document, so
 * a rollback gives the number back and the series stays gapless (an AUTO_INCREMENT would not).
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "documentSequenceTable")
public class DocumentSequenceEntity {

    /** Series prefix and year, e.g. {@code FA-2026}. */
    @Id
    @Column(name = "sequenceKey", length = 32)
    private String sequenceKey;

    /** Number the next document of the series gets (starts at 1). */
    @Column(name = "nextValue", nullable = false)
    private Long nextValue;
}
