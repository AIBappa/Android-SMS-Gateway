package com.vlifecycle.smsgateway.data;

import io.objectbox.annotation.Entity;
import io.objectbox.annotation.Id;

@Entity
public class PrefixRule {
    @Id
    public long id;
    public String prefix;      // e.g. "REG", "AD"
    public String webhookUrl;  // destination URL
    public String secret;      // value sent in header X-Secret
    public boolean enabled = true;
}