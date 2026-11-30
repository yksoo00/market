"use client";

import { useCallback, useEffect, useState } from "react";
import { useFormContext, useWatch } from "react-hook-form";
import { FieldShell, FormField, useFieldStatus } from "@/components/auth/FormField";
import { Section, Wide } from "@/components/listing/ListingFormFields";
import { SingleFileUploader } from "@/components/listing/SingleFileUploader";
import type { ListingFormInput } from "@/lib/validation/listing";
import { isWarrantyInput, WARRANTY_COVERAGES, warrantyEndDate } from "@/lib/warranty";
import { listing } from "@/messages/listing";

const t = listing.form;

const DOCS = [
  { name: "testReport", uploadKind: "listing-test-report", label: t.testReport },
  { name: "certificateOfAuthen", uploadKind: "listing-certificate", label: t.certificate },
] as const;
type DocName = (typeof DOCS)[number]["name"];

interface Props {
  /** 보증 끝나는 날의 기준일 YYYY-MM-DD — 등록은 오늘, 수정은 그 매물의 등록일 */
  baseDate: string;
  /** 수정 화면: 이미 저장된 파일 키 */
  initialKeys?: Partial<Record<DocName, string>>;
  onUploadingChange: (uploading: boolean) => void;
}

/** 보증기간(일)·불량지원·대체품·서류 두 가지. 등록·수정 폼이 같이 쓴다 (2026-11-30 추가등록 화면을 합침) */
export function WarrantyDocsFields({ baseDate, initialKeys, onUploadingChange }: Props) {
  const { control, register, setValue, formState } = useFormContext<ListingFormInput>();
  const days = useWatch({ control, name: "warrantyPeriod" });
  const testReport = useWatch({ control, name: "testReport" });
  const certificate = useWatch({ control, name: "certificateOfAuthen" });
  const values: Record<DocName, string> = { testReport, certificateOfAuthen: certificate };
  const coverage = useFieldStatus<ListingFormInput>("warrantyCoverage");
  const [uploading, setUploading] = useState<Record<DocName, boolean>>({ testReport: false, certificateOfAuthen: false });
  const anyUploading = uploading.testReport || uploading.certificateOfAuthen;
  useEffect(() => onUploadingChange(anyUploading), [anyUploading, onUploadingChange]);

  // 업로더의 effect 의존성이라 참조가 바뀌지 않게
  const setTestReport = useCallback((key: string) => setValue("testReport", key, { shouldValidate: true, shouldDirty: true }), [setValue]);
  const setCertificate = useCallback((key: string) => setValue("certificateOfAuthen", key, { shouldValidate: true, shouldDirty: true }), [setValue]);
  const reportUploading = useCallback((u: boolean) => setUploading((p) => (p.testReport === u ? p : { ...p, testReport: u })), []);
  const certificateUploading = useCallback((u: boolean) => setUploading((p) => (p.certificateOfAuthen === u ? p : { ...p, certificateOfAuthen: u })), []);
  const handlers = {
    testReport: { onChange: setTestReport, onUploadingChange: reportUploading },
    certificateOfAuthen: { onChange: setCertificate, onUploadingChange: certificateUploading },
  };

  return (
    <Section title={t.sectionWarranty}>
      <FormField<ListingFormInput>
        inline
        name="warrantyPeriod"
        label={t.warrantyDays}
        inputMode="numeric"
        maxLength={4}
        placeholder={t.warrantyDaysPlaceholder}
        className="font-mono tabular-nums"
        note={days && isWarrantyInput(days) ? <span className="text-ink-2">{t.warrantyUntil(warrantyEndDate(baseDate, Number(days)))}</span> : undefined}
      />
      <FieldShell inline label={t.warrantyCoverage} htmlFor="warrantyCoverage" error={coverage.error}>
        <select
          id="warrantyCoverage"
          {...register("warrantyCoverage")}
          className="h-11 w-full rounded-md border border-line bg-surface px-3 text-[15px] outline-none focus-visible:border-primary focus-visible:ring-2 focus-visible:ring-primary/30"
        >
          {WARRANTY_COVERAGES.map((c) => (
            <option key={c} value={c}>
              {c === "" ? t.coverageNone : c}
            </option>
          ))}
        </select>
      </FieldShell>
      {DOCS.map((doc) => (
        <Wide key={doc.name}>
          <SingleFileUploader
            uploadKind={doc.uploadKind}
            checkKind="pdf"
            label={doc.label}
            hint={t.docHint}
            pickLabel={t.docPick}
            removeLabel={t.docRemove(doc.label)}
            value={values[doc.name]}
            initialKey={initialKeys?.[doc.name] || undefined}
            onChange={handlers[doc.name].onChange}
            onUploadingChange={handlers[doc.name].onUploadingChange}
            error={formState.errors[doc.name]?.message}
          />
        </Wide>
      ))}
    </Section>
  );
}
