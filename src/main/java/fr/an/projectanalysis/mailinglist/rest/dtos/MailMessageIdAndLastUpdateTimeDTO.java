package fr.an.projectanalysis.mailinglist.rest.dtos;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A message id ("id"), with the version of the message. */
@Data
@NoArgsConstructor @AllArgsConstructor
public class MailMessageIdAndLastUpdateTimeDTO {

    /** Message-ID, as returned by the "query-ids" endpoint. */
    public String id;

    /** Opaque version of the message, equal to {@code MailMessageDTO.version}: a cached copy is current iff equal. */
    public String version;

}
